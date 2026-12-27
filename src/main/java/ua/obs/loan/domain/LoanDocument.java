package ua.obs.loan.domain;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Reference and content binding; document bytes and signature evidence belong to documents. */
public record LoanDocument(
        UUID documentId,
        String templateCode,
        String templateVersion,
        String sha256,
        UUID signingRequestId,
        boolean signed) {

    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");

    public LoanDocument {
        DomainChecks.required(documentId, "documentId");
        templateCode = DomainChecks.text(templateCode, "templateCode", 128);
        templateVersion = DomainChecks.text(templateVersion, "templateVersion", 64);
        DomainChecks.require(sha256 != null && SHA256.matcher(sha256).matches(),
                "sha256 must contain exactly 64 hexadecimal characters");
        sha256 = sha256.toLowerCase(Locale.ROOT);
        DomainChecks.require(!signed || signingRequestId != null,
                "A signed document must reference its signing request");
    }

    public LoanDocument signingRequested(UUID requestId) {
        DomainChecks.required(requestId, "signingRequestId");
        DomainChecks.require(signingRequestId == null || signingRequestId.equals(requestId),
                "Document is already bound to another signing request");
        return signingRequestId != null ? this
                : new LoanDocument(documentId, templateCode, templateVersion, sha256, requestId, false);
    }

    public LoanDocument markSigned(UUID expectedSigningRequestId) {
        DomainChecks.required(expectedSigningRequestId, "signingRequestId");
        DomainChecks.require(expectedSigningRequestId.equals(signingRequestId),
                "Signing request does not match the document binding");
        return signed ? this
                : new LoanDocument(documentId, templateCode, templateVersion, sha256, signingRequestId, true);
    }
}
