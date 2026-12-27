package ua.obs.loan.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SubmissionStore {
    record Delivery(UUID id,UUID clientId,String payload,int attempts) {}
    void enqueue(UUID id,UUID clientId,String payload,Instant now);
    List<UUID> due(Instant now);
    Delivery claim(UUID id,Instant now);
    boolean completed(UUID id);
    void complete(UUID id);
    void failed(UUID id,String code,Instant now);
}
