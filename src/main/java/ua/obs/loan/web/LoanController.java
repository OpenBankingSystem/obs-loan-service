package ua.obs.loan.web;

import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import ua.obs.loan.application.*;
import ua.obs.loan.application.port.DocumentGateway;
import ua.obs.loan.domain.*;
import ua.obs.loan.infrastructure.security.*;

@RestController
@RequestMapping("/api/v1/loans")
public class LoanController {
    private final OfferOperations offers;
    private final ApplicationOperations applications;
    private final AgreementOperations agreements;
    private final LoanAccess access;
    public LoanController(OfferOperations offers,ApplicationOperations applications,AgreementOperations agreements,LoanAccess access) {
        this.offers=offers; this.applications=applications; this.agreements=agreements; this.access=access;
    }
    @GetMapping("/offers") public PageResponse<LoanOffer> offers(@CurrentActor Actor actor,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        readOffers(actor); return PageResponse.from(offers.list(page,size));
    }
    @GetMapping("/offers/{id}") public LoanOffer offer(@CurrentActor Actor actor,@PathVariable UUID id) { readOffers(actor); return offers.get(id); }
    @PostMapping("/offers/{id}/schedule-preview") public PaymentSchedule preview(@CurrentActor Actor actor,@PathVariable UUID id,@RequestBody LoanTerms terms) {
        readOffers(actor); offers.get(id).validateTerms(terms,LocalDate.now(java.time.Clock.systemUTC())); return PaymentSchedule.calculate(terms);
    }
    @PostMapping("/applications") @ResponseStatus(HttpStatus.CREATED)
    public LoanApplication create(@CurrentActor Actor actor,@RequestHeader("Idempotency-Key") String key,@RequestBody ApplicationOperations.CreateApplication command) { return applications.create(actor,command,key); }
    @GetMapping("/applications") public PageResponse<LoanApplication> applications(@CurrentActor Actor actor,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return PageResponse.from(applications.list(actor,page,size)); }
    @GetMapping("/applications/{id}") public LoanApplication application(@CurrentActor Actor actor,@PathVariable UUID id) { return applications.get(actor,id); }
    @GetMapping("/applications/{id}/schedule") public PaymentSchedule schedule(@CurrentActor Actor actor,@PathVariable UUID id) { return PaymentSchedule.calculate(applications.get(actor,id).terms()); }
    @PostMapping("/applications/{id}/documents") public LoanApplication prepare(@CurrentActor Actor actor,@PathVariable UUID id) { return applications.prepare(actor,id); }
    @GetMapping(value="/applications/{id}/documents/{documentId}/content",produces="text/html;charset=UTF-8")
    public ResponseEntity<byte[]> content(@CurrentActor Actor actor,@PathVariable UUID id,@PathVariable UUID documentId) {
        return ResponseEntity.ok().header("Content-Disposition","attachment; filename=loan-application-"+documentId+".html")
                .header("Content-Security-Policy","default-src 'none'; style-src 'unsafe-inline'; sandbox")
                .body(applications.documentContent(actor,id,documentId));
    }
    @PostMapping("/applications/{id}/documents/{documentId}/signing-requests")
    public DocumentGateway.Document signing(@CurrentActor Actor actor,@PathVariable UUID id,@PathVariable UUID documentId) { return applications.requestSigning(actor,id,documentId); }
    public record Signature(UUID keyId,String signatureBase64) { @Override public String toString() { return "Signature[keyId="+keyId+"]"; } }
    @PostMapping("/applications/{id}/documents/{documentId}/signatures")
    public LoanApplication sign(@CurrentActor Actor actor,@PathVariable UUID id,@PathVariable UUID documentId,@RequestHeader("Idempotency-Key") String key,@RequestBody Signature signature) {
        return applications.sign(actor,id,documentId,signature.keyId(),signature.signatureBase64(),key);
    }
    @PostMapping("/applications/{id}/documents/{documentId}/confirm-signature")
    public LoanApplication confirm(@CurrentActor Actor actor,@PathVariable UUID id,@PathVariable UUID documentId) { return applications.confirmSigned(actor,id,documentId); }
    @PostMapping("/applications/{id}/submit") @ResponseStatus(HttpStatus.ACCEPTED)
    public LoanApplication submit(@CurrentActor Actor actor,@PathVariable UUID id) { return applications.submit(actor,id); }
    @GetMapping("/agreements") public PageResponse<LoanAgreement> agreements(@CurrentActor Actor actor,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return PageResponse.from(agreements.list(actor,page,size)); }
    @GetMapping("/agreements/{id}") public LoanAgreement agreement(@CurrentActor Actor actor,@PathVariable UUID id) { return agreements.get(actor,id); }
    @GetMapping("/agreements/{id}/schedule") public List<LoanAgreement.Installment> agreementSchedule(@CurrentActor Actor actor,@PathVariable UUID id) { return agreements.get(actor,id).installments(); }
    @GetMapping("/calendar") public List<AgreementOperations.CalendarEntry> calendar(@CurrentActor Actor actor,@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(required=false) UUID agreementId) { return agreements.calendar(actor,from,to,agreementId); }
    private void readOffers(Actor actor) { access.require(actor,"LOANS_READ","READ","LOAN_OFFER",""); }
}
