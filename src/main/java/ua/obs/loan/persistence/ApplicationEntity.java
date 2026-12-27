package ua.obs.loan.persistence;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "loan_application", schema = "loan", uniqueConstraints = @UniqueConstraint(columnNames = {"client_id", "idempotency_key"}))
public class ApplicationEntity {
    @Id public UUID id;
    @Column(name = "client_id", nullable = false) public UUID clientId;
    @Column(name = "idempotency_key", nullable = false, length = 128) public String idempotencyKey;
    @Column(nullable = false, length = 64) public String fingerprint;
    @Column(nullable = false, columnDefinition = "text") public String payload;
    @Column(nullable = false, length = 40) public String status;
    @Version public long version;
    protected ApplicationEntity() {}
    public ApplicationEntity(UUID id, UUID clientId, String key, String fingerprint, String payload, String status) {
        this.id = id; this.clientId = clientId; this.idempotencyKey = key; this.fingerprint = fingerprint; this.payload = payload; this.status = status;
    }
}
