package ua.obs.loan.persistence;

import java.time.LocalDate;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.application.port.OfferStore;
import ua.obs.loan.domain.LoanOffer;

@Repository
public class JpaOfferStore implements OfferStore {
    private final OfferRepository repository;
    private final ObjectMapper json;
    public JpaOfferStore(OfferRepository repository,ObjectMapper json) { this.repository=repository; this.json=json; }
    @Override public Page<LoanOffer> available(LocalDate date,int page,int size) { return repository.available(date,PageRequest.of(page,size,Sort.by("id"))).map(e -> json.readValue(e.payload,LoanOffer.class)); }
    @Override public Optional<LoanOffer> get(UUID id) { return repository.findById(id).map(e -> json.readValue(e.payload,LoanOffer.class)); }
    @Override @Transactional public void save(LoanOffer offer) {
        var entity=repository.findById(offer.id()).orElseGet(() -> new OfferEntity(offer.id()));
        entity.bankCode=offer.bankCode(); entity.active=offer.active(); entity.validFrom=offer.validFrom(); entity.validUntil=offer.validUntil(); entity.payload=json.writeValueAsString(offer); repository.save(entity);
    }
}
