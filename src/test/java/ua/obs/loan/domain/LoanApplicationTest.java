package ua.obs.loan.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoanApplicationTest {
    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");
    private static final String HASH = "0123456789abcdef".repeat(4);

    @Test
    void requiresEveryBoundDocumentSignedBeforeBankSubmission() {
        var draft = draft();
        var firstDocument = document();
        var secondDocument = document();
        var firstSigningRequest = UUID.randomUUID();
        var secondSigningRequest = UUID.randomUUID();

        var prepared = draft.documentsPrepared(List.of(firstDocument, secondDocument), NOW.plusSeconds(1))
                .signingRequested(firstDocument.documentId(), firstSigningRequest, NOW.plusSeconds(2))
                .signingRequested(secondDocument.documentId(), secondSigningRequest, NOW.plusSeconds(3));
        var partiallySigned = prepared.documentSigned(firstDocument.documentId(), firstSigningRequest, NOW.plusSeconds(4));
        assertEquals(LoanApplicationStatus.DOCUMENTS_PREPARED, partiallySigned.status());
        assertThrows(IllegalArgumentException.class, () -> partiallySigned.submissionRequested(NOW.plusSeconds(5)));

        var signed = partiallySigned.documentSigned(secondDocument.documentId(), secondSigningRequest, NOW.plusSeconds(5));
        var pending = signed.submissionRequested(NOW.plusSeconds(6));
        var submitted = pending.submitted("bank-reference-123", NOW.plusSeconds(7));

        assertEquals(LoanApplicationStatus.DRAFT, draft.status());
        assertTrue(draft.documents().isEmpty());
        assertEquals(LoanApplicationStatus.SIGNED, signed.status());
        assertEquals(LoanApplicationStatus.SUBMISSION_PENDING, pending.status());
        assertEquals(LoanApplicationStatus.SUBMITTED, submitted.status());
        assertEquals("bank-reference-123", submitted.submissionReference());
        assertEquals(NOW.plusSeconds(7), submitted.submittedAt());
        assertSame(draft.offerSnapshot(), submitted.offerSnapshot());
        assertSame(draft.terms(), submitted.terms());
        assertEquals(draft.repaymentAccountId(), submitted.repaymentAccountId());
        assertEquals(LoanApplicationStatus.REJECTED, submitted.rejected("Bank declined", NOW.plusSeconds(8)).status());
    }

    @Test
    void rejectsSkippingStatesAndReplacingDocumentsAfterSigningStarted() {
        var draft = draft();
        assertThrows(IllegalArgumentException.class, () -> draft.submissionRequested(NOW));
        assertThrows(IllegalArgumentException.class, () -> draft.submitted("bank-reference", NOW));
        assertThrows(IllegalArgumentException.class, () -> draft.rejected("reason", NOW));
        assertThrows(IllegalArgumentException.class, () -> draft.documentsPrepared(List.of(), NOW));

        var prepared = draft.documentsPrepared(List.of(document()), NOW);
        assertThrows(IllegalArgumentException.class, () -> prepared.documentsPrepared(List.of(document()), NOW));
        assertThrows(IllegalArgumentException.class, () -> prepared.submitted("bank-reference", NOW));
        assertThrows(IllegalArgumentException.class, () -> prepared.submissionRequested(NOW));
    }

    @Test
    void rejectsUnknownDocumentsMismatchedSigningRequestsAndDuplicateBindings() {
        var document = document();
        var request = UUID.randomUUID();
        var prepared = draft().documentsPrepared(List.of(document), NOW)
                .signingRequested(document.documentId(), request, NOW);

        assertThrows(IllegalArgumentException.class,
                () -> prepared.documentSigned(UUID.randomUUID(), request, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> prepared.documentSigned(document.documentId(), UUID.randomUUID(), NOW));
        assertThrows(IllegalArgumentException.class,
                () -> prepared.signingRequested(document.documentId(), UUID.randomUUID(), NOW));
        assertThrows(IllegalArgumentException.class,
                () -> draft().documentsPrepared(List.of(document, document), NOW));

        var secondDocument = document();
        var twoDocuments = draft().documentsPrepared(List.of(document, secondDocument), NOW)
                .signingRequested(document.documentId(), request, NOW);
        assertThrows(IllegalArgumentException.class,
                () -> twoDocuments.signingRequested(secondDocument.documentId(), request, NOW));
    }

    @Test
    void duplicateSignatureNotificationCannotRegressSubmittedState() {
        var document = document();
        var request = UUID.randomUUID();
        var signed = draft().documentsPrepared(List.of(document), NOW)
                .signingRequested(document.documentId(), request, NOW)
                .documentSigned(document.documentId(), request, NOW);
        var pending = signed.submissionRequested(NOW);
        assertSame(pending, pending.submissionRequested(NOW.plusSeconds(1)));

        var submitted = pending.submitted("bank-reference", NOW);
        assertSame(submitted, submitted.documentSigned(document.documentId(), request, NOW.plusSeconds(1)));
        assertSame(submitted, submitted.submitted("bank-reference", NOW.plusSeconds(1)));
        assertEquals(LoanApplicationStatus.SUBMITTED, submitted.status());
        assertEquals("bank-reference", submitted.submissionReference());
    }

    @Test
    void validatesHistoricalOfferAtCreationAndDoesNotExpireItsFrozenApplication() {
        var historicalOffer = offer(LocalDate.of(2020, 1, 1), LocalDate.of(2020, 1, 31), true);
        var historicalTerms = terms(LocalDate.of(2020, 1, 31));
        var document = document();
        var request = UUID.randomUUID();
        var application = LoanApplication.draft(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                        UUID.randomUUID(), historicalOffer, historicalTerms, Instant.parse("2020-01-15T12:00:00Z"))
                .documentsPrepared(List.of(document), NOW)
                .signingRequested(document.documentId(), request, NOW)
                .documentSigned(document.documentId(), request, NOW)
                .submissionRequested(NOW)
                .submitted("bank-reference", NOW);

        assertEquals(LoanApplicationStatus.SUBMITTED, application.status());
        assertEquals(historicalOffer, application.offerSnapshot());
        assertThrows(IllegalArgumentException.class,
                () -> LoanApplication.draft(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                        historicalOffer, terms(LocalDate.of(2026, 11, 30)), NOW));
    }

    @Test
    void constructorRejectsForgedRestoredStatesAndChangedOfferBindings() {
        var draft = draft();
        var unsignedDocument = document();
        assertThrows(IllegalArgumentException.class,
                () -> restore(draft, LoanApplicationStatus.SIGNED, List.of(unsignedDocument), null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> restore(draft, LoanApplicationStatus.SUBMITTED, List.of(unsignedDocument), NOW, "reference", null));
        assertThrows(IllegalArgumentException.class,
                () -> restore(draft, LoanApplicationStatus.DRAFT, List.of(unsignedDocument), null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> restore(draft, LoanApplicationStatus.DRAFT, List.of(), NOW, "reference", null));
        var wrongTemplate = new LoanDocument(UUID.randomUUID(), "different-template", "1", HASH, null, false);
        assertThrows(IllegalArgumentException.class,
                () -> draft.documentsPrepared(List.of(wrongTemplate), NOW));
        var wrongVersion = new LoanDocument(UUID.randomUUID(), "term-loan", "2", HASH, null, false);
        assertThrows(IllegalArgumentException.class,
                () -> draft.documentsPrepared(List.of(wrongVersion), NOW));

        var changedRate = new LoanTerms(new BigDecimal("10000"), "UAH", 12, new BigDecimal("1"),
                RepaymentType.ANNUITY, LocalDate.of(2026, 11, 30));
        assertThrows(IllegalArgumentException.class,
                () -> LoanApplication.draft(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                        draft.offerSnapshot(), changedRate, NOW));
    }

    @Test
    void defensivelyCopiesDocumentsAndRejectsBackdatedTransitions() {
        var source = new ArrayList<>(List.of(document()));
        var prepared = draft().documentsPrepared(source, NOW.plusSeconds(1));
        source.clear();
        assertEquals(1, prepared.documents().size());
        assertThrows(UnsupportedOperationException.class, () -> prepared.documents().clear());
        assertThrows(IllegalArgumentException.class,
                () -> prepared.signingRequested(prepared.documents().getFirst().documentId(), UUID.randomUUID(), NOW));
    }

    @Test
    void rejectsPastFirstPaymentAndInvalidDocumentHashes() {
        assertThrows(IllegalArgumentException.class,
                () -> LoanApplication.draft(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                        offer(LocalDate.of(2026, 1, 1), null, true), terms(LocalDate.of(2026, 10, 23)), NOW));
        assertThrows(IllegalArgumentException.class,
                () -> new LoanDocument(UUID.randomUUID(), "term-loan", "1", "not-a-hash", null, false));
        assertThrows(IllegalArgumentException.class,
                () -> new LoanDocument(UUID.randomUUID(), "term-loan", "1", HASH, null, true));
    }

    private static LoanApplication restore(LoanApplication source, LoanApplicationStatus status,
                                            List<LoanDocument> documents, Instant submittedAt,
                                            String reference, String reason) {
        return new LoanApplication(source.id(), source.clientId(), source.userId(), source.repaymentAccountId(),
                source.offerSnapshot(), source.terms(), status, documents, source.createdAt(), source.updatedAt(),
                submittedAt, reference, reason);
    }

    private static LoanApplication draft() {
        return LoanApplication.draft(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                offer(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), true),
                terms(LocalDate.of(2026, 11, 30)), NOW);
    }

    private static LoanTerms terms(LocalDate firstPaymentDate) {
        return new LoanTerms(new BigDecimal("10000"), "UAH", 12, new BigDecimal("18"), RepaymentType.ANNUITY,
                firstPaymentDate);
    }

    private static LoanDocument document() {
        return new LoanDocument(UUID.randomUUID(), "term-loan", "1", HASH, null, false);
    }

    private static LoanOffer offer(LocalDate validFrom, LocalDate validUntil, boolean active) {
        return new LoanOffer(UUID.randomUUID(), "bank", "Business term loan", LoanType.TERM_LOAN, "UAH",
                new BigDecimal("1000"), new BigDecimal("1000000"), 1, 60, new BigDecimal("18"),
                RepaymentType.ANNUITY, "term-loan", "1", active, validFrom, validUntil);
    }
}
