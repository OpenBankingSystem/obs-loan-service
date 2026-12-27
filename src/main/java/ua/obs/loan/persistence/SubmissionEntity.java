package ua.obs.loan.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "submission_outbox", schema = "loan")
public class SubmissionEntity {
    @Id public UUID id;
    @Column(name = "client_id", nullable = false) public UUID clientId;
    @Column(nullable = false, columnDefinition = "text") public String payload;
    @Column(name = "next_attempt", nullable = false) public Instant nextAttempt;
    @Column(nullable = false) public int attempts;
    @Column(nullable = false) public boolean completed;
    @Column(name = "last_error", length = 80) public String lastError;
    @Version public long version;
    protected SubmissionEntity() {}
    public SubmissionEntity(UUID id, UUID clientId, String payload, Instant now) { this.id=id; this.clientId=clientId; this.payload=payload; this.nextAttempt=now; }
}
