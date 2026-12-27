package ua.obs.loan.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

/** Immutable aggregate with frozen offer, externally owned account/document references, and explicit transitions. */
public record LoanApplication(
        UUID id,
        UUID clientId,
        UUID userId,
        UUID repaymentAccountId,
        LoanOffer offerSnapshot,
        LoanTerms terms,
        LoanApplicationStatus status,
        List<LoanDocument> documents,
        Instant createdAt,
        Instant updatedAt,
        Instant submittedAt,
        String submissionReference,
        String rejectionReason) {

    public LoanApplication {
        DomainChecks.required(id, "application id");
        DomainChecks.required(clientId, "clientId");
        DomainChecks.required(userId, "userId");
        DomainChecks.required(repaymentAccountId, "repaymentAccountId");
        DomainChecks.required(offerSnapshot, "offerSnapshot");
        DomainChecks.required(terms, "terms");
        DomainChecks.required(status, "status");
        DomainChecks.required(documents, "documents");
        DomainChecks.require(documents.stream().noneMatch(java.util.Objects::isNull),
                "Documents must not contain null references");
        documents = List.copyOf(documents);
        DomainChecks.required(createdAt, "createdAt");
        DomainChecks.required(updatedAt, "updatedAt");
        DomainChecks.require(!updatedAt.isBefore(createdAt), "updatedAt must not precede createdAt");
        var applicationDate = LocalDate.ofInstant(createdAt, ZoneOffset.UTC);
        offerSnapshot.validateTerms(terms, applicationDate);
        DomainChecks.require(!terms.firstPaymentDate().isBefore(applicationDate),
                "First payment date must not precede the application date");

        var documentIds = new HashSet<UUID>();
        var signingRequestIds = new HashSet<UUID>();
        for (var document : documents) {
            DomainChecks.require(documentIds.add(document.documentId()), "Document references must be unique");
            DomainChecks.require(document.signingRequestId() == null || signingRequestIds.add(document.signingRequestId()),
                    "Signing request references must be unique");
            DomainChecks.require(document.templateCode().equals(offerSnapshot.documentTemplateCode())
                            && document.templateVersion().equals(offerSnapshot.documentTemplateVersion()),
                    "Document template must match the frozen offer");
        }

        if (status == LoanApplicationStatus.DRAFT) {
            DomainChecks.require(documents.isEmpty(), "A draft must not contain prepared documents");
        } else {
            DomainChecks.require(!documents.isEmpty(), "Prepared applications must reference documents");
            boolean allSigned = documents.stream().allMatch(LoanDocument::signed);
            DomainChecks.require(status == LoanApplicationStatus.DOCUMENTS_PREPARED ? !allSigned : allSigned,
                    "Document signature state does not match application status");
        }

        boolean sentToBank = status == LoanApplicationStatus.SUBMITTED || status == LoanApplicationStatus.REJECTED;
        if (sentToBank) {
            DomainChecks.required(submittedAt, "submittedAt");
            DomainChecks.require(!submittedAt.isBefore(createdAt) && !submittedAt.isAfter(updatedAt),
                    "submittedAt must be between createdAt and updatedAt");
            submissionReference = DomainChecks.text(submissionReference, "submissionReference", 200);
        } else {
            DomainChecks.require(submittedAt == null && submissionReference == null,
                    "Only submitted applications may carry submission details");
        }
        if (status == LoanApplicationStatus.REJECTED) {
            rejectionReason = DomainChecks.text(rejectionReason, "rejectionReason", 1000);
        } else {
            DomainChecks.require(rejectionReason == null, "Only rejected applications may carry a rejection reason");
        }
    }

    public static LoanApplication draft(UUID id, UUID clientId, UUID userId, UUID repaymentAccountId,
                                        LoanOffer offerSnapshot, LoanTerms terms, Instant now) {
        return new LoanApplication(id, clientId, userId, repaymentAccountId, offerSnapshot, terms,
                LoanApplicationStatus.DRAFT, List.of(), now, now, null, null, null);
    }

    public LoanApplication documentsPrepared(List<LoanDocument> preparedDocuments, Instant now) {
        requireStatus(LoanApplicationStatus.DRAFT);
        DomainChecks.required(preparedDocuments, "documents");
        DomainChecks.require(preparedDocuments.stream().allMatch(document -> document != null
                        && document.signingRequestId() == null && !document.signed()),
                "Newly prepared documents must not already carry signing requests");
        return copy(LoanApplicationStatus.DOCUMENTS_PREPARED, preparedDocuments, now, null, null, null);
    }

    public LoanApplication signingRequested(UUID documentId, UUID signingRequestId, Instant now) {
        requireStatus(LoanApplicationStatus.DOCUMENTS_PREPARED);
        return updateDocument(documentId, document -> document.signingRequested(signingRequestId), now);
    }

    public LoanApplication documentSigned(UUID documentId, UUID signingRequestId, Instant now) {
        DomainChecks.require(status == LoanApplicationStatus.DOCUMENTS_PREPARED
                        || status == LoanApplicationStatus.SIGNED || status == LoanApplicationStatus.SUBMISSION_PENDING
                        || status == LoanApplicationStatus.SUBMITTED || status == LoanApplicationStatus.REJECTED,
                "Application has no prepared document to sign");
        return updateDocument(documentId, document -> document.markSigned(signingRequestId), now);
    }

    public LoanApplication submissionRequested(Instant now) {
        if (status == LoanApplicationStatus.SUBMISSION_PENDING) {
            return this;
        }
        requireStatus(LoanApplicationStatus.SIGNED);
        return copy(LoanApplicationStatus.SUBMISSION_PENDING, documents, now, null, null, null);
    }

    public LoanApplication submitted(String reference, Instant now) {
        if (status == LoanApplicationStatus.SUBMITTED && submissionReference.equals(reference)) {
            return this;
        }
        requireStatus(LoanApplicationStatus.SUBMISSION_PENDING);
        return copy(LoanApplicationStatus.SUBMITTED, documents, now, now, reference, null);
    }

    public LoanApplication rejected(String reason, Instant now) {
        requireStatus(LoanApplicationStatus.SUBMITTED);
        return copy(LoanApplicationStatus.REJECTED, documents, now, submittedAt, submissionReference, reason);
    }

    private LoanApplication updateDocument(UUID documentId, UnaryOperator<LoanDocument> update, Instant now) {
        DomainChecks.required(documentId, "documentId");
        var updated = new ArrayList<>(documents);
        for (int index = 0; index < documents.size(); index++) {
            var previous = documents.get(index);
            if (previous.documentId().equals(documentId)) {
                var changed = update.apply(previous);
                if (changed == previous) {
                    return this;
                }
                updated.set(index, changed);
                var nextStatus = updated.stream().allMatch(LoanDocument::signed)
                        ? LoanApplicationStatus.SIGNED : LoanApplicationStatus.DOCUMENTS_PREPARED;
                return copy(nextStatus, updated, now, null, null, null);
            }
        }
        throw new IllegalArgumentException("Document does not belong to the application");
    }

    private LoanApplication copy(LoanApplicationStatus nextStatus, List<LoanDocument> nextDocuments, Instant now,
                                 Instant nextSubmittedAt, String nextSubmissionReference, String nextRejectionReason) {
        DomainChecks.required(now, "now");
        DomainChecks.require(!now.isBefore(updatedAt), "Transition timestamp must not precede updatedAt");
        return new LoanApplication(id, clientId, userId, repaymentAccountId, offerSnapshot, terms, nextStatus,
                nextDocuments, createdAt, now, nextSubmittedAt, nextSubmissionReference, nextRejectionReason);
    }

    private void requireStatus(LoanApplicationStatus expected) {
        DomainChecks.require(status == expected, "Expected application status " + expected + ", actual " + status);
    }
}
