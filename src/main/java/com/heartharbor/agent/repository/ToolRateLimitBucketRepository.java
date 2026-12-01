package com.heartharbor.agent.repository;

import com.heartharbor.agent.domain.ToolRateLimitBucket;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ToolRateLimitBucketRepository extends JpaRepository<ToolRateLimitBucket, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ToolRateLimitBucket b where b.id = :id")
    Optional<ToolRateLimitBucket> findLockedById(@Param("id") String id);
}
