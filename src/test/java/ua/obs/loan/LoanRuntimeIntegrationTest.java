package ua.obs.loan;

import ua.obs.loan.domain.LoanAgreement;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.application.*;
import ua.obs.loan.application.port.*;
import ua.obs.loan.domain.*;
import ua.obs.loan.infrastructure.account.AccountsGateway;
import ua.obs.loan.infrastructure.security.*;
import ua.obs.loan.persistence.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@ActiveProfiles("test")
class LoanRuntimeIntegrationTest {
    @Autowired ApplicationOperations operations;
    @Autowired OfferOperations offers;
    @Autowired AgreementOperations agreements;
    @Autowired ApplicationRepository applications;
    @Autowired SubmissionRepository outbox;
    @Autowired AgreementRepository agreementRepository;
    @Autowired OfferRepository offerRepository;
    @Autowired SubmissionRelay relay;
    @Autowired ObjectMapper json;
    @MockitoBean LoanAccess access;
    @MockitoBean AccountsGateway accounts;
    @MockitoBean DocumentGateway documents;
    @MockitoBean BankGateway bank;
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    Actor actor;
    UUID offerId;
    UUID accountId;
    UUID documentId;
    UUID signingId;
    LoanTerms terms;
    byte[] content="<html>immutable loan terms</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    String hash;
    @BeforeEach void setup() throws Exception {
        outbox.deleteAll(); applications.deleteAll(); agreementRepository.deleteAll(); offerRepository.deleteAll();
        actor=new Actor(Ids.next(),Ids.next(),Ids.next(),"corporate-token"); accountId=Ids.next(); offerId=Ids.next(); documentId=Ids.next(); signingId=Ids.next();
        when(access.authenticate("corporate-token")).thenReturn(actor);
        hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content));
        LocalDate today=LocalDate.now(Clock.systemUTC());
        terms=new LoanTerms(new BigDecimal("10000.00"),"UAH",12,new BigDecimal("18"),RepaymentType.ANNUITY,today.plusMonths(1));
        offers.publish(new LoanOffer(offerId,"BANK","Business credit",LoanType.TERM_LOAN,"UAH",new BigDecimal("100"),new BigDecimal("1000000"),1,60,new BigDecimal("18"),RepaymentType.ANNUITY,"TERM_LOAN_APPLICATION","1",true,today.minusDays(1),null));
        when(documents.generate(any())).thenAnswer(call -> document(call.getArgument(0),false,false));
        when(documents.requestSigning(any(),any())).thenAnswer(call -> document(call.getArgument(0),true,false));
        when(documents.sign(any(),any(),any(),anyString(),anyString(),anyString())).thenAnswer(call -> document(call.getArgument(0),true,true));
        when(documents.evidence(any(),any())).thenAnswer(call -> document(call.getArgument(0),true,true));
        when(documents.content(any(),any())).thenReturn(content);
        when(bank.submit(any(),anyString())).thenReturn(new BankGateway.Receipt("BANK-APPLICATION-123"));
    }
    @Test void persistedWorkflowSignsQueuesAndDeliversOnce() {
        var draft=create("create-1");
        assertThat(create("create-1").id()).isEqualTo(draft.id());
        assertThat(operations.prepare(actor,draft.id()).status()).isEqualTo(LoanApplicationStatus.DOCUMENTS_PREPARED);
        var request=operations.requestSigning(actor,draft.id(),documentId);
        assertThat(request.signingRequestId()).isEqualTo(signingId);
        assertThat(operations.sign(actor,draft.id(),documentId,Ids.next(),"Y21z","signature-1").status()).isEqualTo(LoanApplicationStatus.SIGNED);
        assertThat(operations.submit(actor,draft.id()).status()).isEqualTo(LoanApplicationStatus.SUBMISSION_PENDING);
        assertThat(operations.submit(actor,draft.id()).status()).isEqualTo(LoanApplicationStatus.SUBMISSION_PENDING);
        assertThat(outbox.count()).isOne();
        assertThat(outbox.findById(draft.id()).orElseThrow().payload).contains("contentBase64","authorizationEvidence");
        assertThat(outbox.findById(draft.id()).orElseThrow().payload).doesNotContain("corporate-token");
        relay.deliver(draft.id()); relay.deliver(draft.id());
        var submitted=operations.get(actor,draft.id());
        assertThat(submitted.status()).isEqualTo(LoanApplicationStatus.SUBMITTED);
        assertThat(submitted.submissionReference()).isEqualTo("BANK-APPLICATION-123");
        verify(bank,times(1)).submit(eq(draft.id()),anyString());
    }
    @Test void networkFailureRetainsDurableJobAndRetriesSameBankKey() {
        var draft=signed(); operations.submit(actor,draft.id());
        when(bank.submit(any(),anyString())).thenThrow(new LoanProblem(503,"BANK_TIMEOUT")).thenReturn(new BankGateway.Receipt("RECOVERED"));
        relay.deliver(draft.id());
        assertThat(operations.get(actor,draft.id()).status()).isEqualTo(LoanApplicationStatus.SUBMISSION_PENDING);
        var pending=outbox.findById(draft.id()).orElseThrow(); assertThat(pending.completed).isFalse();
        pending.nextAttempt=Instant.EPOCH; outbox.saveAndFlush(pending);
        relay.deliver(draft.id());
        assertThat(operations.get(actor,draft.id()).submissionReference()).isEqualTo("RECOVERED");
        verify(bank,times(2)).submit(eq(draft.id()),eq(pending.payload));
    }
    @Test void unsignedAndTamperedDocumentsCannotBeSubmitted() {
        var draft=create("create");
        assertThatThrownBy(() -> operations.submit(actor,draft.id())).isInstanceOf(LoanProblem.class);
        operations.prepare(actor,draft.id()); operations.requestSigning(actor,draft.id(),documentId);
        var invalid=new DocumentGateway.Document(documentId,Ids.next(),draft.id(),1,hash,signingId,"SIGNED","TERM_LOAN_APPLICATION",1,hash,"e30=",json.readTree("{}"));
        doReturn(invalid).when(documents).evidence(any(),any());
        assertThatThrownBy(() -> operations.confirmSigned(actor,draft.id(),documentId)).isInstanceOf(LoanProblem.class).hasMessage("DOCUMENT_BINDING_MISMATCH");
        assertThat(outbox.count()).isZero();
    }
    @Test void tenantAndIdempotencyIsolationAndOfferSnapshotArePersistent() {
        var draft=create("same-key");
        Actor stranger=new Actor(Ids.next(),Ids.next(),Ids.next(),"stranger-token");
        assertThatThrownBy(() -> operations.get(stranger,draft.id())).isInstanceOf(LoanProblem.class).hasMessage("APPLICATION_NOT_FOUND");
        var changed=new ApplicationOperations.CreateApplication(offerId,Ids.next(),terms);
        assertThatThrownBy(() -> operations.create(actor,changed,"same-key")).isInstanceOf(LoanProblem.class).hasMessage("IDEMPOTENCY_CONFLICT");
        LoanOffer old=offers.get(offerId);
        offers.publish(new LoanOffer(old.id(),old.bankCode(),"New product",old.loanType(),old.currency(),old.minAmount(),old.maxAmount(),old.minTermMonths(),old.maxTermMonths(),new BigDecimal("22"),old.repaymentType(),old.documentTemplateCode(),old.documentTemplateVersion(),old.active(),old.validFrom(),old.validUntil()));
        assertThat(operations.get(actor,draft.id()).offerSnapshot().annualInterestRate()).isEqualByComparingTo("18");
    }
    @Test void bankCalendarUsesAuthoritativePaidAmountsAndStableRevisions() {
        LocalDate today=LocalDate.now(Clock.systemUTC());
        var agreement=new LoanAgreement(Ids.next(),actor.clientId(),"BANK","external-1","LOAN-1",LoanType.TERM_LOAN,"UAH",LoanAgreement.Status.ACTIVE,1,
                List.of(new LoanAgreement.AccountReference(accountId,LoanAgreement.AccountRole.PRINCIPAL_DUE)),
                List.of(new LoanAgreement.Installment(1,today.minusDays(1),new BigDecimal("100"),new BigDecimal("10"),BigDecimal.ZERO,new BigDecimal("50")),
                        new LoanAgreement.Installment(2,today.plusMonths(1),new BigDecimal("100"),new BigDecimal("8"),BigDecimal.ZERO,new BigDecimal("108"))),Instant.now());
        agreements.sync(agreement); agreements.sync(agreement);
        var calendar=agreements.calendar(actor,today.minusMonths(1),today.plusMonths(2));
        assertThat(calendar).hasSize(2); assertThat(calendar.getFirst().state()).isEqualTo("OVERDUE");
        assertThat(calendar.getFirst().remainingAmount()).isEqualByComparingTo("60"); assertThat(calendar.getLast().state()).isEqualTo("PAID");
        assertThat(agreements.list(actor,0,20).getTotalElements()).isOne();
        verify(accounts,atLeastOnce()).requireLoanAccount(actor,accountId,"UAH");
    }
    @Test void httpApiAuthenticatesAndSerializesPersistedModels() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/loans/offers").servletPath("/api/v1/loans/offers"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/loans/offers").servletPath("/api/v1/loans/offers").header("Authorization","Bearer corporate-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.items[0].id").value(offerId.toString()));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/loans/applications").servletPath("/api/v1/loans/applications")
                .header("Authorization","Bearer corporate-token").header("Idempotency-Key","http-create")
                .contentType("application/json").content(json.writeValueAsBytes(new ApplicationOperations.CreateApplication(offerId,accountId,terms))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("DRAFT"));
    }
    private LoanApplication create(String key) { return operations.create(actor,new ApplicationOperations.CreateApplication(offerId,accountId,terms),key); }
    private LoanApplication signed() {
        var draft=create("create"); operations.prepare(actor,draft.id()); operations.requestSigning(actor,draft.id(),documentId);
        return operations.confirmSigned(actor,draft.id(),documentId);
    }
    private DocumentGateway.Document document(LoanApplication a,boolean registered,boolean signed) {
        return new DocumentGateway.Document(documentId,a.clientId(),a.id(),1,hash,registered?signingId:null,signed?"SIGNED":"GENERATED","TERM_LOAN_APPLICATION",1,registered?hash:null,registered?"e30=":null,signed?json.valueToTree(Map.of("state","VERIFIED")):null);
    }
}
