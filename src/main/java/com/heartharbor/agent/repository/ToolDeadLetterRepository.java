package com.heartharbor.agent.repository;

import com.heartharbor.agent.domain.ToolDeadLetter;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ToolDeadLetterRepository extends JpaRepository<ToolDeadLetter, Long> {
}
