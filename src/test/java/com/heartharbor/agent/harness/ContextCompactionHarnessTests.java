package com.heartharbor.agent.harness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.ChatMessage;
import com.heartharbor.agent.domain.ChatSession;
import com.heartharbor.agent.domain.MessageRole;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.repository.ChatMessageRepository;
import com.heartharbor.agent.service.PrivacySanitizer;
import com.heartharbor.agent.service.agent.AgentContext;
import com.heartharbor.agent.service.agent.MemoryAgent;
import com.heartharbor.agent.service.memory.ShortTermMemoryService;
import com.heartharbor.agent.service.memory.ShortTermMemoryService.MemoryMessage;
import com.heartharbor.agent.service.memory.UserProfileMemoryService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Verifies Redis-first lookup, MySQL fallback/backfill, sliding window trimming, and PII sanitization. */
class ContextCompactionHarnessTests {

    @Test
    void redisHitSkipsMysqlAndAppliesWindowTrimming() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getChat().setHistoryLimit(3); // max 6 messages in modelHistory

        ChatMessageRepository messageRepository = mock(ChatMessageRepository.class);
        ShortTermMemoryService shortTermMemoryService = mock(ShortTermMemoryService.class);
        UserProfileMemoryService profileService = mock(UserProfileMemoryService.class);
        ScriptedAiClient aiClient = new ScriptedAiClient();

        List<MemoryMessage> longRedisHistory = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            longRedisHistory.add(new MemoryMessage(
                    i % 2 == 1 ? MessageRole.USER : MessageRole.ASSISTANT,
                    "历史消息-" + i + " 联系 13800138000"));
        }
        when(shortTermMemoryService.recent("sess-redis")).thenReturn(longRedisHistory);
        when(profileService.profileBrief(any(), anyString())).thenReturn("近期有期末考试压力。");

        MemoryAgent memoryAgent = new MemoryAgent(
                messageRepository, shortTermMemoryService, properties,
                new PrivacySanitizer(), aiClient, profileService);

        AgentContext context = new AgentContext(user(), session(10L, "sess-redis"), "当前问题", "当前问题");
        memoryAgent.act(context);

        verify(messageRepository, never()).findTop20BySession_IdOrderByCreatedAtDesc(any());
        assertThat(context.previousHistory()).hasSize(10);
        assertThat(context.modelHistory()).hasSize(6);
        assertThat(context.modelHistory().get(5).content()).isEqualTo("当前问题");
        assertThat(context.modelHistory()).allSatisfy(msg -> assertThat(msg.content()).doesNotContain("13800138000"));
        assertThat(context.memoryBrief()).contains("近期有期末考试压力");
    }

    @Test
    void redisMissFallsBackToMysqlReversesOrderAndBackfillsRedis() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getChat().setHistoryLimit(5);

        ChatMessageRepository messageRepository = mock(ChatMessageRepository.class);
        ShortTermMemoryService shortTermMemoryService = mock(ShortTermMemoryService.class);
        UserProfileMemoryService profileService = mock(UserProfileMemoryService.class);
        ScriptedAiClient aiClient = new ScriptedAiClient();

        ChatMessage newer = chatMessage(MessageRole.ASSISTANT, "第二句（较新）");
        ChatMessage older = chatMessage(MessageRole.USER, "第一句（较早）");
        when(shortTermMemoryService.recent("sess-mysql")).thenReturn(List.of());
        when(messageRepository.findTop20BySession_IdOrderByCreatedAtDesc(20L))
                .thenReturn(new ArrayList<>(List.of(newer, older)));
        when(profileService.profileBrief(any(), anyString())).thenReturn("无已保存用户画像。");

        MemoryAgent memoryAgent = new MemoryAgent(
                messageRepository, shortTermMemoryService, properties,
                new PrivacySanitizer(), aiClient, profileService);

        AgentContext context = new AgentContext(user(), session(20L, "sess-mysql"), "第三句", "第三句");
        memoryAgent.act(context);

        verify(shortTermMemoryService).refresh(eq("sess-mysql"), anyList());
        assertThat(context.previousHistory()).extracting(msg -> msg.content())
                .containsExactly("第一句（较早）", "第二句（较新）");
        assertThat(context.modelHistory()).extracting(msg -> msg.content())
                .containsExactly("第一句（较早）", "第二句（较新）", "第三句");
    }

    private UserAccount user() {
        UserAccount user = new UserAccount();
        user.setUsername("student");
        user.setDisplayName("Demo Student");
        return user;
    }

    private ChatSession session(Long id, String publicId) {
        ChatSession session = new ChatSession();
        ReflectionTestUtils.setField(session, "id", id);
        session.setPublicId(publicId);
        return session;
    }

    private ChatMessage chatMessage(MessageRole role, String content) {
        ChatMessage message = new ChatMessage();
        message.setRole(role);
        message.setContent(content);
        return message;
    }
}
