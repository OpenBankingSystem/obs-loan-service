package ua.obs.loan.persistence;

import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.application.LoanProblem;
import ua.obs.loan.application.port.AgreementStore;
import ua.obs.loan.domain.LoanAgreement;

@Repository
public class JpaAgreementStore implements AgreementStore {
    private final AgreementRepository repository;
    private final ObjectMapper json;
    public JpaAgreementStore(AgreementRepository repository,ObjectMapper json) { this.repository=repository; this.json=json; }
    @Override @Transactional public LoanAgreement sync(LoanAgreement agreement) {
        var entity=repository.findById(agreement.id()).orElseGet(() -> new AgreementEntity(agreement.id()));
        if (entity.payload!=null) {
            if (!entity.clientId.equals(agreement.clientId()) || !entity.providerCode.equals(agreement.providerCode()) || !entity.externalLoanId.equals(agreement.externalLoanId())) throw new LoanProblem(409,"AGREEMENT_IDENTITY_CHANGED");
            if (agreement.bankRevision()<entity.bankRevision) throw new LoanProblem(409,"STALE_BANK_REVISION");
            if (agreement.bankRevision()==entity.bankRevision) {
                if (!decode(entity).equals(agreement)) throw new LoanProblem(409,"BANK_REVISION_CONFLICT");
                return decode(entity);
            }
        }
        entity.clientId=agreement.clientId(); entity.providerCode=agreement.providerCode(); entity.externalLoanId=agreement.externalLoanId();
        entity.bankRevision=agreement.bankRevision(); entity.payload=json.writeValueAsString(agreement); repository.save(entity); return agreement;
    }
    @Override public Optional<LoanAgreement> get(UUID clientId,UUID id) { return repository.findByIdAndClientId(id,clientId).map(this::decode); }
    @Override public Page<LoanAgreement> list(UUID clientId,int page,int size) { return repository.findByClientId(clientId,PageRequest.of(page,size,Sort.by("id"))).map(this::decode); }
    @Override public List<LoanAgreement> calendarAgreements(UUID clientId) { return repository.findTop201ByClientIdOrderById(clientId).stream().map(this::decode).toList(); }
    private LoanAgreement decode(AgreementEntity entity) { return json.readValue(entity.payload,LoanAgreement.class); }
}
