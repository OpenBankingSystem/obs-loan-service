package ua.obs.loan.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentScheduleTest {

    @Test
    void annuityMatchesKnownPaymentAndRepaysRoundingResidual() {
        var schedule = PaymentSchedule.calculate(terms("100000", "UAH", 12, "12", RepaymentType.ANNUITY,
                LocalDate.of(2026, 1, 31)));

        assertEquals(new BigDecimal("8884.88"), schedule.installments().getFirst().total());
        assertEquals(new BigDecimal("1000.00"), schedule.installments().getFirst().interest());
        assertEquals(new BigDecimal("7884.88"), schedule.installments().getFirst().principal());
        assertEquals(new BigDecimal("100000.00"), schedule.totalPrincipal());
        assertEquals(new BigDecimal("0.00"), schedule.installments().getLast().outstandingPrincipal());
        assertMoneyInvariants(schedule, "UAH", new BigDecimal("100000.00"));
    }

    @Test
    void differentiatedAndBulletChargeInterestOnTheirActualOutstandingPrincipal() {
        var differentiated = PaymentSchedule.calculate(terms("1200", "UAH", 3, "12",
                RepaymentType.DIFFERENTIATED, LocalDate.of(2026, 1, 15)));
        assertEquals(new BigDecimal("400.00"), differentiated.installments().getFirst().principal());
        assertEquals(new BigDecimal("12.00"), differentiated.installments().get(0).interest());
        assertEquals(new BigDecimal("8.00"), differentiated.installments().get(1).interest());
        assertEquals(new BigDecimal("4.00"), differentiated.installments().get(2).interest());
        assertEquals(new BigDecimal("1224.00"), differentiated.totalAmount());

        var bullet = PaymentSchedule.calculate(terms("1200", "UAH", 3, "12", RepaymentType.BULLET,
                LocalDate.of(2026, 1, 15)));
        assertEquals(new BigDecimal("0.00"), bullet.installments().getFirst().principal());
        assertEquals(new BigDecimal("12.00"), bullet.installments().get(1).total());
        assertEquals(new BigDecimal("1212.00"), bullet.installments().getLast().total());
        assertEquals(new BigDecimal("1236.00"), bullet.totalAmount());
    }

    @Test
    void keepsTheOriginalDayAnchorAcrossShortMonthsAndLeapYears() {
        var monthEnd = PaymentSchedule.calculate(terms("100", "UAH", 3, "0", RepaymentType.ANNUITY,
                LocalDate.of(2028, 1, 31)));
        assertEquals(LocalDate.of(2028, 2, 29), monthEnd.installments().get(1).dueDate());
        assertEquals(LocalDate.of(2028, 3, 31), monthEnd.installments().get(2).dueDate());

        var februaryEnd = PaymentSchedule.calculate(terms("100", "UAH", 3, "0", RepaymentType.ANNUITY,
                LocalDate.of(2026, 2, 28)));
        assertEquals(LocalDate.of(2026, 3, 31), februaryEnd.installments().get(1).dueDate());
        assertEquals(LocalDate.of(2026, 4, 30), februaryEnd.installments().get(2).dueDate());

        var thirtieth = PaymentSchedule.calculate(terms("100", "UAH", 3, "0", RepaymentType.ANNUITY,
                LocalDate.of(2026, 1, 30)));
        assertEquals(LocalDate.of(2026, 2, 28), thirtieth.installments().get(1).dueDate());
        assertEquals(LocalDate.of(2026, 3, 30), thirtieth.installments().get(2).dueDate());
    }

    @Test
    void zeroInterestAndSmallPrincipalNeverLoseOrCreateMoney() {
        var schedule = PaymentSchedule.calculate(terms("0.01", "UAH", 600, "0", RepaymentType.ANNUITY,
                LocalDate.of(2026, 10, 24)));
        assertEquals(new BigDecimal("0.00"), schedule.totalInterest());
        assertEquals(new BigDecimal("0.01"), schedule.installments().getLast().principal());
        assertEquals(600, schedule.installments().size());
        assertMoneyInvariants(schedule, "UAH", new BigDecimal("0.01"));
    }

    @Test
    void reconcilesAllRepaymentTypesAcrossRatesCurrenciesAndTerms() {
        for (var repaymentType : RepaymentType.values()) {
            for (var currency : new String[]{"UAH", "JPY", "KWD", "CLF"}) {
                for (int term : new int[]{1, 3, 12, 600}) {
                    for (var rate : new String[]{"0", "0.00000001", "18.5", "1000"}) {
                        var schedule = PaymentSchedule.calculate(terms("12345", currency, term, rate,
                                repaymentType, LocalDate.of(2026, 10, 24)));
                        assertEquals(term, schedule.installments().size());
                        assertMoneyInvariants(schedule, currency, new BigDecimal("12345"));
                    }
                }
            }
        }
    }

    @Test
    void rejectsUnsupportedMinorUnitsExcessivePrecisionAndInvalidTerms() {
        assertThrows(IllegalArgumentException.class,
                () -> terms("0.001", "UAH", 12, "18", RepaymentType.ANNUITY, LocalDate.now()));
        assertThrows(IllegalArgumentException.class,
                () -> terms("1.5", "JPY", 12, "18", RepaymentType.ANNUITY, LocalDate.now()));
        assertThrows(IllegalArgumentException.class,
                () -> terms("1", "XXX", 12, "18", RepaymentType.ANNUITY, LocalDate.now()));
        assertThrows(IllegalArgumentException.class,
                () -> terms("1E+1000000", "UAH", 12, "18", RepaymentType.ANNUITY, LocalDate.now()));
        assertThrows(IllegalArgumentException.class,
                () -> terms("999999999999999999", "UAH", 12, "18", RepaymentType.ANNUITY, LocalDate.now()));
        assertThrows(IllegalArgumentException.class,
                () -> terms("100", "UAH", 601, "18", RepaymentType.ANNUITY, LocalDate.now()));
        assertThrows(IllegalArgumentException.class,
                () -> terms("100", "UAH", 12, "-1", RepaymentType.ANNUITY, LocalDate.now()));
    }

    private static LoanTerms terms(String principal, String currency, int months, String rate,
                                   RepaymentType repaymentType, LocalDate firstPaymentDate) {
        return new LoanTerms(new BigDecimal(principal), currency, months, new BigDecimal(rate), repaymentType,
                firstPaymentDate);
    }

    private static void assertMoneyInvariants(PaymentSchedule schedule, String currency, BigDecimal expectedPrincipal) {
        int scale = Currency.getInstance(currency).getDefaultFractionDigits();
        var principalSum = BigDecimal.ZERO;
        var interestSum = BigDecimal.ZERO;
        var balance = expectedPrincipal.setScale(scale);
        for (var installment : schedule.installments()) {
            assertTrue(installment.principal().signum() >= 0);
            assertTrue(installment.interest().signum() >= 0);
            assertEquals(scale, installment.principal().scale());
            assertEquals(scale, installment.interest().scale());
            assertEquals(scale, installment.total().scale());
            assertEquals(installment.principal().add(installment.interest()), installment.total());
            balance = balance.subtract(installment.principal());
            assertEquals(balance, installment.outstandingPrincipal());
            assertTrue(balance.signum() >= 0);
            principalSum = principalSum.add(installment.principal());
            interestSum = interestSum.add(installment.interest());
        }
        assertEquals(expectedPrincipal.setScale(scale), principalSum);
        assertEquals(0, balance.signum());
        assertEquals(principalSum, schedule.totalPrincipal());
        assertEquals(interestSum, schedule.totalInterest());
        assertEquals(principalSum.add(interestSum), schedule.totalAmount());
    }
}
