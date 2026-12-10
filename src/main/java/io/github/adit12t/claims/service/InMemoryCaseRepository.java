package io.github.adit12t.claims.service;

import io.github.adit12t.claims.domain.CaseStatus;
import io.github.adit12t.claims.domain.ExceptionCase;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class InMemoryCaseRepository implements CaseRepository {

    private final Map<String, ExceptionCase> cases = new ConcurrentHashMap<>();

    @Override
    public void save(ExceptionCase c) {
        cases.put(c.caseId(), c);
    }

    @Override
    public Optional<ExceptionCase> find(String caseId) {
        return Optional.ofNullable(cases.get(caseId));
    }

    @Override
    public List<ExceptionCase> findByStatus(CaseStatus status) {
        return cases.values().stream().filter(c -> c.status() == status)
                .sorted(Comparator.comparing(ExceptionCase::createdAt)).toList();
    }

    @Override
    public List<ExceptionCase> recent(int limit) {
        return cases.values().stream().sorted(Comparator.comparing(ExceptionCase::createdAt).reversed()
                .thenComparing(ExceptionCase::caseId)).limit(limit).toList();
    }

    @Override
    public Map<CaseStatus, Long> countByStatus() {
        return cases.values().stream().collect(Collectors.groupingBy(ExceptionCase::status, Collectors.counting()));
    }
}
