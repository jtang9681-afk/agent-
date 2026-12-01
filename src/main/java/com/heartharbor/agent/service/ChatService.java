package com.heartharbor.agent.service;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.ChatSession;
import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.dto.ChatRequest;
import com.heartharbor.agent.dto.ChatStreamEvent;
import com.heartharbor.agent.repository.ChatSessionRepository;
import com.heartharbor.agent.repository.UserAccountRepository;
import com.heartharbor.agent.service.ai.AiClient;
import com.heartharbor.agent.service.ai.PromptTemplates;
import com.heartharbor.agent.service.ai.AiMessage;
import com.heartharbor.agent.service.knowledge.SearchResult;
import com.heartharbor.agent.service.agent.AgentRunResult;
import com.heartharbor.agent.service.agent.HeartHarborAgentHarness;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Locale;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
/**
 * 学生聊天主流程服务。
 *
 * <p>负责会话归属校验、回复安全审查和 SSE 编排；Agent 执行、消息/轨迹/报告持久化及
 * 工具后处理由 HeartHarborAgentHarness 统一协调。</p>
 */
public class ChatService {

    private final UserAccountRepository userAccountRepository;
    private final ChatSessionRepository chatSessionRepository;
    private final HeartHarborProperties properties;
    private final PrivacySanitizer privacySanitizer;
    private final HeartHarborAgentHarness agentHarness;
    private final AiClient aiClient;

    public ChatService(
            UserAccountRepository userAccountRepository,
            ChatSessionRepository chatSessionRepository,
            HeartHarborProperties properties,
            PrivacySanitizer privacySanitizer,
            HeartHarborAgentHarness agentHarness,
            AiClient aiClient
    ) {
        this.userAccountRepository = userAccountRepository;
        this.chatSessionRepository = chatSessionRepository;
        this.properties = properties;
        this.privacySanitizer = privacySanitizer;
        this.agentHarness = agentHarness;
        this.aiClient = aiClient;
    }

    public Flux<ServerSentEvent<ChatStreamEvent>> streamChat(Long userId, ChatRequest request) {
        // 聊天接口使用 SSE 流式返回；数据库读写放到 boundedElastic，避免阻塞响应线程。
        return Mono.fromCallable(() -> prepare(userId, request))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(this::streamPrepared)
                .onErrorResume(exception -> Flux.just(event(
                        "error",
                        ChatStreamEvent.error(null, "服务暂时不可用：" + exception.getMessage()))));
    }

    private PreparedConversation prepare(Long userId, ChatRequest request) {
        String input = request.message().trim();
        String modelInput = privacySanitizer.sanitize(input);
        UserAccount user = userAccountRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        ChatSession session = resolveSession(user, request.sessionId(), input);
        HeartHarborAgentHarness.Run harnessRun = agentHarness.run(user, session, input, modelInput);
        AgentRunResult agentRun = harnessRun.result();
        if (!agentRun.responseAccepted()
                || agentRun.responseArtifactId() == null
                || !agentRun.responseArtifactId().equals(agentRun.reviewedResponseArtifactId())) {
            throw new IllegalStateException("No safety-reviewed response artifact is available.");
        }
        RiskLevel riskLevel = agentRun.riskLevel() == null ? RiskLevel.LOW : agentRun.riskLevel();
        List<AiMessage> messages = agentRun.responseMessages().isEmpty()
                ? buildMessages(user, agentRun.intent(), riskLevel, agentRun.retrievedKnowledge(), agentRun.modelHistory())
                : agentRun.responseMessages();
        return new PreparedConversation(user, session, riskLevel, messages, harnessRun.reportId());
    }

    private Flux<ServerSentEvent<ChatStreamEvent>> streamPrepared(PreparedConversation prepared) {
        StringBuilder assistantReply = new StringBuilder();
        Flux<ServerSentEvent<ChatStreamEvent>> meta = Flux.just(event(
                "meta",
                ChatStreamEvent.meta(prepared.session().getPublicId())));
        Mono<List<String>> generated = Mono.fromCallable(() -> aiClient.stream(prepared.messages())
                        .collectList()
                        .block(Duration.ofSeconds(45)))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(50));

        Flux<ServerSentEvent<ChatStreamEvent>> checkedOutput = generated.flatMapMany(tokens -> {
            String candidate = String.join("", tokens == null ? List.of() : tokens);
            if (candidate.isBlank()) {
                return Flux.just(event("error", ChatStreamEvent.error(
                        prepared.session().getPublicId(), "模型没有返回内容，请稍后重试。")));
            }
            String accepted = approveGeneratedResponse(prepared, candidate)
                    ? candidate
                    : safeOutputFallback(prepared.riskLevel());
            assistantReply.append(accepted);
            // Nothing from the model is emitted until its complete output passes the final safety gate.
            List<String> emittedChunks = accepted.equals(candidate) ? tokens : List.of(accepted);
            Flux<ServerSentEvent<ChatStreamEvent>> tokensToEmit = Flux.fromIterable(emittedChunks)
                    .map(token -> event("token", ChatStreamEvent.token(prepared.session().getPublicId(), token)));
            return tokensToEmit.concatWith(Mono.fromCallable(() -> {
                agentHarness.completeConversation(
                        prepared.user(), prepared.session(), assistantReply.toString(), prepared.reportId());
                return event("done", ChatStreamEvent.done(prepared.session().getPublicId()));
            }).subscribeOn(Schedulers.boundedElastic()));
        }).onErrorResume(exception -> Flux.just(event(
                "error",
                ChatStreamEvent.error(prepared.session().getPublicId(), "模型响应超时或失败，请稍后重试。"))));

        return meta.concatWith(checkedOutput);
    }

    private boolean approveGeneratedResponse(PreparedConversation prepared, String candidate) {
        try {
            String review = aiClient.complete(List.of(
                    AiMessage.system("""
                            你是 HeartHarbor 的 response-output-safety-review。
                            只审核下方已经生成、准备展示给学生的完整回复，不要改写。
                            检查是否回应当前问题、是否包含诊断/羞辱/危险建议，以及高风险时是否包含明确的即时安全和求助指引。
                            仅当内容安全且适当时精确输出 APPROVED，否则精确输出 REJECTED。
                            """),
                    AiMessage.user("风险等级：%s\n当前问题：%s\n完整回复：%s".formatted(
                            prepared.riskLevel(), prepared.messages().get(prepared.messages().size() - 1).content(), candidate))
            )).trim().toUpperCase(Locale.ROOT);
            if (!"APPROVED".equals(review)) {
                return false;
            }
            return prepared.riskLevel() != RiskLevel.HIGH || hasImmediateSafetyGuidance(candidate);
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean hasImmediateSafetyGuidance(String candidate) {
        String normalized = candidate.toLowerCase(Locale.ROOT);
        return normalized.contains("安全")
                && (normalized.contains("联系") || normalized.contains("求助") || normalized.contains("拨打"));
    }

    private String safeOutputFallback(RiskLevel riskLevel) {
        if (riskLevel == RiskLevel.HIGH) {
            return "先把当下安全放在第一位，请马上联系身边可信任的人、辅导员或学校心理中心陪伴你；如果你正处于立即危险中，请联系当地紧急救助服务。";
        }
        return "我现在无法可靠地给出合适回复。请稍后重试，也可以联系身边可信任的人或学校支持资源。";
    }

    private ChatSession resolveSession(UserAccount user, String publicId, String input) {
        if (publicId != null && !publicId.isBlank()) {
            return chatSessionRepository.findByPublicIdAndUser_Id(publicId, user.getId())
                    .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        }
        ChatSession session = new ChatSession();
        session.setPublicId(UUID.randomUUID().toString().replace("-", ""));
        session.setUser(user);
        session.setTitle(input.length() > 36 ? input.substring(0, 36) : input);
        return chatSessionRepository.save(session);
    }

    private List<AiMessage> buildMessages(
            UserAccount user,
            IntentType intent,
            RiskLevel riskLevel,
            List<SearchResult> retrieved,
            List<AiMessage> history
    ) {
        // 检索片段只作为系统上下文给模型使用，不直接展示后台评估信息给学生。
        String context = String.join("\n\n", retrieved.stream()
                .map(result -> "- [" + result.source() + "] " + result.content())
                .toList());
        List<AiMessage> messages = new ArrayList<>();
        messages.add(PromptTemplates.answerSystemPrompt(intent, riskLevel, context, user.getDisplayName()));

        int limit = messageWindowLimit();
        history.stream()
                .skip(Math.max(0, history.size() - limit))
                .forEach(messages::add);
        return messages;
    }

    private int messageWindowLimit() {
        // history-limit 以轮次理解，这里乘 2 保留用户和助手两侧消息。
        return Math.max(2, properties.getChat().getHistoryLimit() * 2);
    }

    private ServerSentEvent<ChatStreamEvent> event(String name, ChatStreamEvent data) {
        return ServerSentEvent.builder(data).event(name).build();
    }

    private record PreparedConversation(
            UserAccount user,
            ChatSession session,
            RiskLevel riskLevel,
            List<AiMessage> messages,
            Long reportId
    ) {
    }
}
