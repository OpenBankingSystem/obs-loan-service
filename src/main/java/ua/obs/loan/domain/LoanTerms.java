package ua.obs.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Agreed terms: interest is an annual percentage, for example 18 means 18%. */
public record LoanTerms(
        BigDecimal principal,
        String currency,
        int termMonths,
        BigDecimal annualInterestRate,
        RepaymentType repaymentType,
        LocalDate firstPaymentDate) {

    public LoanTerms {
        currency = DomainChecks.currency(currency);
        principal = DomainChecks.amount(principal, currency, "principal");
        termMonths = DomainChecks.term(termMonths);
        annualInterestRate = DomainChecks.rate(annualInterestRate);
        DomainChecks.required(repaymentType, "repaymentType");
        DomainChecks.required(firstPaymentDate, "firstPaymentDate");
        DomainChecks.require(firstPaymentDate.getYear() >= 1 && firstPaymentDate.getYear() <= 9999 - 50,
                "firstPaymentDate must allow the full repayment period");
    }
}
