package ua.obs.loan.application.port;

import java.util.UUID;

public interface BankGateway {
    record Receipt(String reference) {
        public Receipt { if (reference == null || reference.isBlank() || reference.length() > 200) throw new IllegalArgumentException("INVALID_BANK_REFERENCE"); }
    }
    Receipt submit(UUID applicationId, String immutablePayload);
}
