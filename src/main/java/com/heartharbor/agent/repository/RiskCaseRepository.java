package com.heartharbor.agent.repository;

import com.heartharbor.agent.domain.RiskCase;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface RiskCaseRepository extends JpaRepository<RiskCase, Long> {
    Optional<RiskCase> findByReport_Id(Long reportId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RiskCase> findLockedById(Long id);
}
