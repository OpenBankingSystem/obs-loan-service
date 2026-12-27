package ua.obs.loan.application.port;

import java.util.*;
import org.springframework.data.domain.Page;
import ua.obs.loan.domain.LoanAgreement;

public interface AgreementStore {
    LoanAgreement sync(LoanAgreement agreement);
    Optional<LoanAgreement> get(UUID clientId,UUID id);
    Page<LoanAgreement> list(UUID clientId,int page,int size);
    List<LoanAgreement> calendarAgreements(UUID clientId);
}
