package ua.obs.loan.persistence;

import java.util.*;
import java.util.function.UnaryOperator;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.application.LoanProblem;
import ua.obs.loan.application.port.ApplicationStore;
import ua.obs.loan.domain.LoanApplication;

@Repository
public class JpaApplicationStore implements ApplicationStore {
    private final ApplicationRepository repository;
    private final ObjectMapper json;
    public JpaApplicationStore(ApplicationRepository repository,ObjectMapper json) { this.repository=repository; this.json=json; }
    @Override public Optional<Created> findCreated(UUID clientId,String key) { return repository.findByClientIdAndIdempotencyKey(clientId,key).map(e -> new Created(decode(e),e.fingerprint)); }
    @Override public LoanApplication get(UUID clientId,UUID id) { return repository.findByIdAndClientId(id,clientId).map(this::decode).orElseThrow(() -> new LoanProblem(404,"APPLICATION_NOT_FOUND")); }
    @Override public Page<LoanApplication> list(UUID clientId,int page,int size) { return repository.findByClientId(clientId,PageRequest.of(page,size,Sort.by(Sort.Direction.DESC,"id"))).map(this::decode); }
    @Override @Transactional public void insert(LoanApplication a,String key,String fingerprint) { repository.saveAndFlush(new ApplicationEntity(a.id(),a.clientId(),key,fingerprint,json.writeValueAsString(a),a.status().name())); }
    @Override @Transactional public LoanApplication update(UUID clientId,UUID id,UnaryOperator<LoanApplication> operation) {
        var entity=repository.lock(id,clientId).orElseThrow(() -> new LoanProblem(404,"APPLICATION_NOT_FOUND"));
        var changed=operation.apply(decode(entity)); entity.payload=json.writeValueAsString(changed); entity.status=changed.status().name(); repository.save(entity); return changed;
    }
    private LoanApplication decode(ApplicationEntity entity) { return json.readValue(entity.payload,LoanApplication.class); }
}
