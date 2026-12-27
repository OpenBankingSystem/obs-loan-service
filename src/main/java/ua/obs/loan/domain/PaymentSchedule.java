package ua.obs.loan.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/** Monthly projection using nominal annual percentage / 12; no day-count or holiday adjustment. */
public record PaymentSchedule(
        List<PaymentInstallment> installments,
        BigDecimal totalPrincipal,
        BigDecimal totalInterest,
        BigDecimal totalAmount) {

    private static final MathContext CALCULATION = MathContext.DECIMAL128;
    private static final BigDecimal MONTHLY_PERCENT_DIVISOR = new BigDecimal("1200");

    public PaymentSchedule {
        DomainChecks.required(installments, "installments");
        DomainChecks.require(!installments.isEmpty() && installments.stream().noneMatch(java.util.Objects::isNull),
                "A schedule must contain installments");
        installments = List.copyOf(installments);
        DomainChecks.required(totalPrincipal, "totalPrincipal");
        DomainChecks.required(totalInterest, "totalInterest");
        DomainChecks.required(totalAmount, "totalAmount");
        var principalSum = BigDecimal.ZERO;
        var interestSum = BigDecimal.ZERO;
        for (int index = 0; index < installments.size(); index++) {
            var installment = installments.get(index);
            DomainChecks.require(installment.number() == index + 1, "Installments must be sequential");
            if (index > 0) {
                var previous = installments.get(index - 1);
                DomainChecks.require(installment.dueDate().isAfter(previous.dueDate()),
                        "Installment dates must increase");
                DomainChecks.require(previous.outstandingPrincipal().subtract(installment.principal())
                                .compareTo(installment.outstandingPrincipal()) == 0,
                        "Outstanding principal must reconcile between installments");
            }
            principalSum = principalSum.add(installment.principal());
            interestSum = interestSum.add(installment.interest());
        }
        DomainChecks.require(principalSum.compareTo(totalPrincipal) == 0
                        && interestSum.compareTo(totalInterest) == 0
                        && principalSum.add(interestSum).compareTo(totalAmount) == 0,
                "Schedule totals must reconcile with installments");
        DomainChecks.require(installments.getLast().outstandingPrincipal().signum() == 0,
                "Final installment must repay all principal");
    }

    public static PaymentSchedule calculate(LoanTerms terms) {
        DomainChecks.required(terms, "terms");
        int scale = DomainChecks.scale(terms.currency());
        var monthlyRate = terms.annualInterestRate().divide(MONTHLY_PERCENT_DIVISOR, CALCULATION);
        var regularPayment = regularPayment(terms, monthlyRate, scale);
        var regularPrincipal = terms.principal().divide(BigDecimal.valueOf(terms.termMonths()), scale,
                RoundingMode.HALF_UP);
        var balance = terms.principal();
        var zero = BigDecimal.ZERO.setScale(scale);
        var totalInterest = zero;
        var installments = new ArrayList<PaymentInstallment>(terms.termMonths());

        for (int index = 0; index < terms.termMonths(); index++) {
            var interest = balance.multiply(monthlyRate, CALCULATION).setScale(scale, RoundingMode.HALF_UP);
            var principal = switch (terms.repaymentType()) {
                case ANNUITY -> regularPayment.subtract(interest).max(zero).min(balance);
                case DIFFERENTIATED -> regularPrincipal.min(balance);
                case BULLET -> zero;
            };
            if (index == terms.termMonths() - 1) {
                principal = balance;
            }
            balance = balance.subtract(principal);
            totalInterest = totalInterest.add(interest);
            installments.add(new PaymentInstallment(index + 1, dueDate(terms.firstPaymentDate(), index),
                    principal, interest, principal.add(interest), balance));
        }
        return new PaymentSchedule(installments, terms.principal(), totalInterest,
                terms.principal().add(totalInterest));
    }

    private static BigDecimal regularPayment(LoanTerms terms, BigDecimal monthlyRate, int scale) {
        if (terms.repaymentType() != RepaymentType.ANNUITY || monthlyRate.signum() == 0) {
            return terms.principal().divide(BigDecimal.valueOf(terms.termMonths()), scale, RoundingMode.HALF_UP);
        }
        var growth = BigDecimal.ONE.add(monthlyRate, CALCULATION).pow(terms.termMonths(), CALCULATION);
        return terms.principal().multiply(monthlyRate, CALCULATION).multiply(growth, CALCULATION)
                .divide(growth.subtract(BigDecimal.ONE), scale, RoundingMode.HALF_UP);
    }

    private static LocalDate dueDate(LocalDate firstPaymentDate, int offset) {
        var result = firstPaymentDate.plusMonths(offset);
        return firstPaymentDate.getDayOfMonth() == firstPaymentDate.lengthOfMonth()
                ? result.with(TemporalAdjusters.lastDayOfMonth()) : result;
    }
}
