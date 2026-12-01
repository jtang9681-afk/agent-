package com.heartharbor.agent.repository;

import com.heartharbor.agent.domain.ToolAuditRecord;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ToolAuditRecordRepository extends JpaRepository<ToolAuditRecord, Long> {
    Optional<ToolAuditRecord> findByJobIdAndAttemptNo(Long jobId, int attemptNo);
}
