package ua.obs.loan.application.port;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import ua.obs.loan.domain.LoanOffer;

public interface OfferStore {
    Page<LoanOffer> available(LocalDate date,int page,int size);
    Optional<LoanOffer> get(UUID id);
    void save(LoanOffer offer);
}
