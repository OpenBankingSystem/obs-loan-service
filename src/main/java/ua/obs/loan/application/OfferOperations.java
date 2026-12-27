package ua.obs.loan.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.domain.*;
import ua.obs.loan.application.port.OfferStore;

@Service
public class OfferOperations {
    private final OfferStore offers;
    private final Clock clock;
    public OfferOperations(OfferStore offers, Clock clock) { this.offers=offers; this.clock=clock; }
    @Transactional(readOnly=true)
    public Page<LoanOffer> list(int page, int size) {
        checkPage(page,size);
        return offers.available(LocalDate.now(clock),page,size);
    }
    @Transactional(readOnly=true)
    public LoanOffer get(UUID id) {
        LoanOffer offer = offers.get(id).orElseThrow(() -> new LoanProblem(404,"OFFER_NOT_FOUND"));
        LocalDate date=LocalDate.now(clock);
        if (!offer.active() || date.isBefore(offer.validFrom()) || offer.validUntil()!=null && date.isAfter(offer.validUntil())) throw new LoanProblem(404,"OFFER_NOT_AVAILABLE");
        return offer;
    }
    @Transactional
    public LoanOffer publish(LoanOffer offer) {
        String expected=offer.loanType().name()+"_APPLICATION";
        if (!expected.equals(offer.documentTemplateCode()) || !"1".equals(offer.documentTemplateVersion())) throw new LoanProblem(400,"UNSUPPORTED_DOCUMENT_TEMPLATE");
        offers.save(offer); return offer;
    }
    public static void checkPage(int page,int size) { if (page<0 || page>10000 || size<1 || size>100) throw new LoanProblem(400,"INVALID_PAGE"); }
}
