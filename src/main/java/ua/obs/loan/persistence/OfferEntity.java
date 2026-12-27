package ua.obs.loan.persistence;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "loan_offer", schema = "loan")
public class OfferEntity {
    @Id public UUID id;
    @Column(nullable = false, columnDefinition = "text") public String payload;
    @Column(name = "bank_code", nullable = false, length = 64) public String bankCode;
    @Column(nullable = false) public boolean active;
    @Column(name="valid_from", nullable=false) public java.time.LocalDate validFrom;
    @Column(name="valid_until") public java.time.LocalDate validUntil;
    @Version public long version;
    protected OfferEntity() {}
    public OfferEntity(UUID id) { this.id = id; }
}
