package ua.obs.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Versioned bank terms and document template, frozen into each application. */
public record LoanOffer(
        UUID id,
        String bankCode,
        String name,
        LoanType loanType,
        String currency,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        int minTermMonths,
        int maxTermMonths,
        BigDecimal annualInterestRate,
        RepaymentType repaymentType,
        String documentTemplateCode,
        String documentTemplateVersion,
        boolean active,
        LocalDate validFrom,
        LocalDate validUntil) {

    public LoanOffer {
        DomainChecks.required(id, "offer id");
        bankCode = DomainChecks.text(bankCode, "bankCode", 64);
        name = DomainChecks.text(name, "offer name", 200);
        DomainChecks.required(loanType, "loanType");
        currency = DomainChecks.currency(currency);
        minAmount = DomainChecks.amount(minAmount, currency, "minAmount");
        maxAmount = DomainChecks.amount(maxAmount, currency, "maxAmount");
        DomainChecks.require(minAmount.compareTo(maxAmount) <= 0, "Offer amount limits are inverted");
        minTermMonths = DomainChecks.term(minTermMonths);
        maxTermMonths = DomainChecks.term(maxTermMonths);
        DomainChecks.require(minTermMonths <= maxTermMonths, "Offer term limits are inverted");
        annualInterestRate = DomainChecks.rate(annualInterestRate);
        DomainChecks.required(repaymentType, "repaymentType");
        documentTemplateCode = DomainChecks.text(documentTemplateCode, "documentTemplateCode", 128);
        documentTemplateVersion = DomainChecks.text(documentTemplateVersion, "documentTemplateVersion", 64);
        DomainChecks.required(validFrom, "validFrom");
        DomainChecks.require(validUntil == null || !validUntil.isBefore(validFrom),
                "Offer expiry must not precede its start");
    }

    public boolean availableOn(LocalDate date) {
        DomainChecks.required(date, "date");
        return active && !date.isBefore(validFrom) && (validUntil == null || !date.isAfter(validUntil));
    }

    public void validateTerms(LoanTerms terms, LocalDate date) {
        DomainChecks.require(availableOn(date), "Offer is not available on the application date");
        validateSnapshotTerms(terms);
    }

    void validateSnapshotTerms(LoanTerms terms) {
        DomainChecks.required(terms, "terms");
        DomainChecks.require(currency.equals(terms.currency()), "Terms currency does not match the offer");
        DomainChecks.require(terms.principal().compareTo(minAmount) >= 0
                        && terms.principal().compareTo(maxAmount) <= 0,
                "Principal is outside the offer limits");
        DomainChecks.require(terms.termMonths() >= minTermMonths && terms.termMonths() <= maxTermMonths,
                "Term is outside the offer limits");
        DomainChecks.require(annualInterestRate.compareTo(terms.annualInterestRate()) == 0,
                "Interest rate does not match the offer");
        DomainChecks.require(repaymentType == terms.repaymentType(), "Repayment type does not match the offer");
    }
}
