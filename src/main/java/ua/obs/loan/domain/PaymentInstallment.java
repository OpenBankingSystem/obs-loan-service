package ua.obs.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

public record PaymentInstallment(
        int number,
        LocalDate dueDate,
        BigDecimal principal,
        BigDecimal interest,
        BigDecimal total,
        BigDecimal outstandingPrincipal) {

    public PaymentInstallment {
        DomainChecks.require(number > 0, "Installment number must be positive");
        DomainChecks.required(dueDate, "dueDate");
        DomainChecks.required(principal, "principal");
        DomainChecks.required(interest, "interest");
        DomainChecks.required(total, "total");
        DomainChecks.required(outstandingPrincipal, "outstandingPrincipal");
        DomainChecks.require(principal.signum() >= 0 && interest.signum() >= 0
                        && outstandingPrincipal.signum() >= 0,
                "Installment amounts must not be negative");
        DomainChecks.require(principal.add(interest).compareTo(total) == 0,
                "Installment total must equal principal plus interest");
    }
}
