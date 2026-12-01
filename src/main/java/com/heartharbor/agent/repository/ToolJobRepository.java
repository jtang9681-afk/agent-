package com.heartharbor.agent.repository;

import com.heartharbor.agent.domain.ToolJob;
import com.heartharbor.agent.domain.ToolJobKind;
import com.heartharbor.agent.domain.ToolJobStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ToolJobRepository extends JpaRepository<ToolJob, Long> {
    Optional<ToolJob> findByReport_IdAndKind(Long reportId, ToolJobKind kind);
    List<ToolJob> findByStatusAndRunAfterLessThanEqualOrderByCreatedAtAsc(
            ToolJobStatus status, Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from ToolJob j where j.id = :id")
    Optional<ToolJob> findLockedById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<ToolJob> findByStatusAndLeaseUntilBefore(ToolJobStatus status, Instant instant);
}
