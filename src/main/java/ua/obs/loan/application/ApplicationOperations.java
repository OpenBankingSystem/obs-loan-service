package ua.obs.loan.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;
import java.util.function.UnaryOperator;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.application.port.DocumentGateway;
import ua.obs.loan.domain.*;
import ua.obs.loan.infrastructure.account.AccountsGateway;
import ua.obs.loan.infrastructure.security.Actor;
import ua.obs.loan.infrastructure.security.LoanAccess;
import ua.obs.loan.application.port.ApplicationStore;
import ua.obs.loan.application.port.SubmissionStore;

@Service
public class ApplicationOperations {
    public record CreateApplication(UUID offerId, UUID repaymentAccountId, LoanTerms terms) {
        public CreateApplication { Objects.requireNonNull(offerId); Objects.requireNonNull(repaymentAccountId); Objects.requireNonNull(terms); }
    }
    private final ApplicationStore applications;
    private final SubmissionStore submissions;
    private final OfferOperations offers;
    private final DocumentGateway documents;
    private final AccountsGateway accounts;
    private final LoanAccess access;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;
    public ApplicationOperations(ApplicationStore applications,SubmissionStore submissions,OfferOperations offers,
            DocumentGateway documents,AccountsGateway accounts,LoanAccess access,ObjectMapper json,Clock clock,TransactionTemplate tx) {
        this.applications=applications; this.submissions=submissions; this.offers=offers; this.documents=documents;
        this.accounts=accounts; this.access=access; this.json=json; this.clock=clock; this.tx=tx;
    }
    public LoanApplication create(Actor actor,CreateApplication command,String key) {
        Ids.idempotency(key); require(actor,"LOANS_CREATE","CREATE",null);
        String fingerprint=hash(json.writeValueAsString(List.of(actor.userId(),command)));
        var previous=applications.findCreated(actor.clientId(),key);
        if (previous.isPresent()) {
            if (!previous.get().fingerprint().equals(fingerprint)) throw new LoanProblem(409,"IDEMPOTENCY_CONFLICT");
            return previous.get().application();
        }
        LoanOffer offer=offers.get(command.offerId());
        accounts.requireRepaymentAccount(actor,command.repaymentAccountId(),command.terms().currency());
        LoanApplication application=LoanApplication.draft(Ids.next(),actor.clientId(),actor.userId(),command.repaymentAccountId(),offer,command.terms(),clock.instant());
        return tx.execute(status -> {
            applications.insert(application,key,fingerprint);
            return application;
        });
    }
    public LoanApplication get(Actor actor,UUID id) { require(actor,"LOANS_READ","READ",id); return owned(actor.clientId(),id); }
    public Page<LoanApplication> list(Actor actor,int page,int size) {
        require(actor,"LOANS_READ","READ",null); OfferOperations.checkPage(page,size);
        var result=applications.list(actor.clientId(),page,size);
        result.forEach(a -> require(actor,"LOANS_READ","READ",a.id())); return result;
    }
    public LoanApplication prepare(Actor actor,UUID id) {
        require(actor,"LOANS_CREATE","CREATE",id); LoanApplication application=owned(actor.clientId(),id);
        if (application.status()!=LoanApplicationStatus.DRAFT) return application;
        var document=documents.generate(application); validate(document,application,null);
        LoanDocument reference=new LoanDocument(document.id(),document.templateCode(),String.valueOf(document.templateVersion()),document.contentHash(),null,false);
        return update(actor.clientId(),id,current -> current.status()==LoanApplicationStatus.DRAFT
                ? current.documentsPrepared(List.of(reference),clock.instant()) : current);
    }
    public DocumentGateway.Document requestSigning(Actor actor,UUID id,UUID documentId) {
        require(actor,"LOANS_SIGN","APPROVE",id); LoanApplication application=owned(actor.clientId(),id);
        LoanDocument reference=reference(application,documentId);
        if (application.status()!=LoanApplicationStatus.DOCUMENTS_PREPARED && application.status()!=LoanApplicationStatus.SIGNED) throw new LoanProblem(409,"APPLICATION_NOT_SIGNABLE");
        var document=documents.requestSigning(application,documentId); validate(document,application,reference);
        if (document.signingRequestId()==null) throw new LoanProblem(502,"SIGNING_REQUEST_MISSING");
        update(actor.clientId(),id,current -> {
            LoanDocument existing=reference(current,documentId);
            if (existing.signingRequestId()!=null) {
                if (!existing.signingRequestId().equals(document.signingRequestId())) throw new LoanProblem(409,"SIGNING_REQUEST_CHANGED");
                return current;
            }
            return current.signingRequested(documentId,document.signingRequestId(),clock.instant());
        });
        return document;
    }
    public LoanApplication sign(Actor actor,UUID id,UUID documentId,UUID keyId,String signature,String key) {
        Ids.idempotency(key); require(actor,"LOANS_SIGN","APPROVE",id);
        if (keyId==null || signature==null || signature.length()>3*1024*1024) throw new LoanProblem(400,"INVALID_SIGNATURE");
        LoanApplication application=owned(actor.clientId(),id); LoanDocument reference=reference(application,documentId);
        if (reference.signed()) return application;
        if (reference.signingRequestId()==null) throw new LoanProblem(409,"SIGNING_REQUEST_REQUIRED");
        var result=documents.sign(application,documentId,keyId,signature,actor.token(),key); validate(result,application,reference);
        return confirmSigned(actor,id,documentId);
    }
    public LoanApplication confirmSigned(Actor actor,UUID id,UUID documentId) {
        require(actor,"LOANS_SIGN","APPROVE",id); LoanApplication application=owned(actor.clientId(),id);
        var reference=reference(application,documentId);
        var evidence=documents.evidence(application,documentId); validate(evidence,application,reference);
        if (!"SIGNED".equals(evidence.state()) || evidence.authorizationEvidence()==null || evidence.authorizationEvidence().isNull()) throw new LoanProblem(409,"DOCUMENT_NOT_SIGNED");
        return update(actor.clientId(),id,current -> reference(current,documentId).signed() ? current
                : current.documentSigned(documentId,evidence.signingRequestId(),clock.instant()));
    }
    public LoanApplication submit(Actor actor,UUID id) {
        require(actor,"LOANS_SUBMIT","SEND",id); LoanApplication application=owned(actor.clientId(),id);
        if (application.status()==LoanApplicationStatus.SUBMISSION_PENDING || application.status()==LoanApplicationStatus.SUBMITTED) return application;
        if (application.status()!=LoanApplicationStatus.SIGNED) throw new LoanProblem(409,"ALL_DOCUMENTS_MUST_BE_SIGNED");
        accounts.requireRepaymentAccount(actor,application.repaymentAccountId(),application.terms().currency());
        var proofs=new ArrayList<Map<String,Object>>();
        for (LoanDocument reference:application.documents()) {
            var evidence=documents.evidence(application,reference.documentId()); validate(evidence,application,reference);
            if (!"SIGNED".equals(evidence.state()) || evidence.authorizationEvidence()==null || evidence.authorizationEvidence().isNull()) throw new LoanProblem(409,"DOCUMENT_NOT_SIGNED");
            byte[] content=documents.content(application.clientId(),reference.documentId());
            if (!hash(content).equals(reference.sha256())) throw new LoanProblem(502,"DOCUMENT_CONTENT_CHANGED");
            proofs.add(Map.of("document",evidence,"contentBase64",Base64.getEncoder().encodeToString(content)));
        }
        String payload=json.writeValueAsString(Map.of("schema","obs-loan-application-v1","application",application,"documents",proofs,"queuedAt",clock.instant()));
        return tx.execute(status -> {
            return applications.update(actor.clientId(),id,current -> {
                if (current.status()==LoanApplicationStatus.SUBMISSION_PENDING || current.status()==LoanApplicationStatus.SUBMITTED) return current;
                LoanApplication pending=current.submissionRequested(clock.instant());
                submissions.enqueue(id,actor.clientId(),payload,clock.instant()); return pending;
            });
        });
    }
    public byte[] documentContent(Actor actor,UUID id,UUID documentId) {
        LoanApplication application=get(actor,id); var reference=reference(application,documentId);
        byte[] bytes=documents.content(actor.clientId(),documentId);
        if (!hash(bytes).equals(reference.sha256())) throw new LoanProblem(502,"DOCUMENT_CONTENT_CHANGED");
        return bytes;
    }
    public LoanApplication owned(UUID clientId,UUID id) { return applications.get(clientId,id); }
    public LoanApplication update(UUID clientId,UUID id,UnaryOperator<LoanApplication> operation) { return applications.update(clientId,id,operation); }
    private void require(Actor actor,String feature,String action,UUID id) { access.require(actor,feature,action,"LOAN_APPLICATION",id==null?"":id.toString()); }
    private static LoanDocument reference(LoanApplication a,UUID id) { return a.documents().stream().filter(d -> d.documentId().equals(id)).findFirst().orElseThrow(() -> new LoanProblem(404,"DOCUMENT_NOT_FOUND")); }
    private static void validate(DocumentGateway.Document d,LoanApplication a,LoanDocument expected) {
        if (d==null || !a.clientId().equals(d.clientId()) || !a.id().equals(d.applicationId()) || d.applicationRevision()!=1
                || !a.offerSnapshot().documentTemplateCode().equals(d.templateCode()) || !a.offerSnapshot().documentTemplateVersion().equals(String.valueOf(d.templateVersion()))
                || d.id()==null || d.contentHash()==null || !d.contentHash().matches("[a-f0-9]{64}")
                || expected!=null && (!expected.documentId().equals(d.id()) || !expected.sha256().equals(d.contentHash())
                || expected.signingRequestId()!=null && !expected.signingRequestId().equals(d.signingRequestId()))) throw new LoanProblem(502,"DOCUMENT_BINDING_MISMATCH");
    }
    private static String hash(String input) { return hash(input.getBytes(StandardCharsets.UTF_8)); }
    private static String hash(byte[] input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
