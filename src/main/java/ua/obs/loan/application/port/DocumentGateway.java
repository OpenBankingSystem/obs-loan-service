package ua.obs.loan.application.port;

import java.util.UUID;
import tools.jackson.databind.JsonNode;
import ua.obs.loan.domain.LoanApplication;

public interface DocumentGateway {
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record Document(UUID id, UUID clientId, UUID applicationId, long applicationRevision, String contentHash,
                    UUID signingRequestId, String state, String templateCode, int templateVersion,
                    String signingHash, String signingContentBase64, JsonNode authorizationEvidence) {}
    Document generate(LoanApplication application);
    Document requestSigning(LoanApplication application, UUID documentId);
    Document sign(LoanApplication application, UUID documentId, UUID keyId, String signatureBase64, String token, String idempotencyKey);
    Document evidence(LoanApplication application, UUID documentId);
    byte[] content(UUID clientId, UUID documentId);
}
