package io.github.adit12t.claims.service;

import io.github.adit12t.claims.domain.CaseStatus;
import io.github.adit12t.claims.domain.ExceptionCase;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface CaseRepository {

    void save(ExceptionCase c);

    Optional<ExceptionCase> find(String caseId);

    List<ExceptionCase> findByStatus(CaseStatus status);

    /** Newest first. */
    List<ExceptionCase> recent(int limit);

    Map<CaseStatus, Long> countByStatus();
}
