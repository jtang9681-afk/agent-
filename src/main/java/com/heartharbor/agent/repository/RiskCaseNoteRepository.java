package com.heartharbor.agent.repository;

import com.heartharbor.agent.domain.RiskCaseNote;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RiskCaseNoteRepository extends JpaRepository<RiskCaseNote, Long> { }
