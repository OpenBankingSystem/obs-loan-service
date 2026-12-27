package ua.obs.loan.application.port;

import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.springframework.data.domain.Page;
import ua.obs.loan.domain.LoanApplication;

public interface ApplicationStore {
    record Created(LoanApplication application,String fingerprint) {}
    Optional<Created> findCreated(UUID clientId,String idempotencyKey);
    LoanApplication get(UUID clientId,UUID id);
    Page<LoanApplication> list(UUID clientId,int page,int size);
    void insert(LoanApplication application,String idempotencyKey,String fingerprint);
    LoanApplication update(UUID clientId,UUID id,UnaryOperator<LoanApplication> operation);
}
