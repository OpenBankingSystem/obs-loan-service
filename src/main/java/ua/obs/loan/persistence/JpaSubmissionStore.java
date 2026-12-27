package ua.obs.loan.persistence;

import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ua.obs.loan.application.port.SubmissionStore;

@Repository
public class JpaSubmissionStore implements SubmissionStore {
    private final SubmissionRepository repository;
    public JpaSubmissionStore(SubmissionRepository repository) { this.repository=repository; }
    @Override @Transactional public void enqueue(UUID id,UUID clientId,String payload,Instant now) { repository.save(new SubmissionEntity(id,clientId,payload,now)); }
    @Override public List<UUID> due(Instant now) { return repository.due(now,PageRequest.of(0,20)); }
    @Override @Transactional public Delivery claim(UUID id,Instant now) {
        var row=repository.lock(id).orElse(null);
        if (row==null || row.completed || row.nextAttempt.isAfter(now)) return null;
        row.attempts++; row.nextAttempt=now.plusSeconds(120); repository.saveAndFlush(row); return new Delivery(row.id,row.clientId,row.payload,row.attempts);
    }
    @Override @Transactional public boolean completed(UUID id) { return repository.lock(id).orElseThrow().completed; }
    @Override @Transactional public void complete(UUID id) { var row=repository.lock(id).orElseThrow(); row.completed=true; row.lastError=null; repository.save(row); }
    @Override @Transactional public void failed(UUID id,String code,Instant now) {
        var row=repository.lock(id).orElseThrow(); if (row.completed) return;
        row.lastError=code; row.nextAttempt=now.plusSeconds(Math.min(3600,5L << Math.min(row.attempts,9))); repository.save(row);
    }
}
