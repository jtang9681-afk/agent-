package com.heartharbor.agent.repository;

import com.heartharbor.agent.domain.McpInvocationAudit;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface McpInvocationAuditRepository extends JpaRepository<McpInvocationAudit, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from McpInvocationAudit a where a.idempotencyKey = :key")
    Optional<McpInvocationAudit> findLockedByIdempotencyKey(@Param("key") String key);

    Optional<McpInvocationAudit> findByIdempotencyKey(String idempotencyKey);
}
