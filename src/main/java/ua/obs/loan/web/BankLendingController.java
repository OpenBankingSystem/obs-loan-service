package ua.obs.loan.web;

import ua.obs.loan.domain.LoanAgreement;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import ua.obs.loan.application.*;
import ua.obs.loan.domain.LoanOffer;

/** Restricted to verified bank adapter workload certificates by the security filter. */
@RestController
@RequestMapping("/internal/v1")
public class BankLendingController {
    private final OfferOperations offers;
    private final AgreementOperations agreements;
    public BankLendingController(OfferOperations offers,AgreementOperations agreements) { this.offers=offers; this.agreements=agreements; }
    @PutMapping("/loan-offers/{id}") public LoanOffer publish(@PathVariable UUID id,@RequestBody LoanOffer offer) {
        if (!id.equals(offer.id())) throw new LoanProblem(400,"OFFER_ID_MISMATCH"); return offers.publish(offer);
    }
    @PutMapping("/loan-agreements/{id}") public LoanAgreement sync(@PathVariable UUID id,@RequestBody LoanAgreement agreement) {
        if (!id.equals(agreement.id())) throw new LoanProblem(400,"AGREEMENT_ID_MISMATCH"); return agreements.sync(agreement);
    }
}
