package ua.obs.loan.persistence;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name="loan_agreement",schema="loan",uniqueConstraints=@UniqueConstraint(columnNames={"client_id","provider_code","external_loan_id"}))
public class AgreementEntity {
    @Id public UUID id;
    @Column(name="client_id",nullable=false) public UUID clientId;
    @Column(name="provider_code",nullable=false,length=64) public String providerCode;
    @Column(name="external_loan_id",nullable=false,length=100) public String externalLoanId;
    @Column(name="bank_revision",nullable=false) public long bankRevision;
    @Column(nullable=false,columnDefinition="text") public String payload;
    @Version public long version;
    protected AgreementEntity() {}
    public AgreementEntity(UUID id) { this.id=id; }
}
