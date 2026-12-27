package ua.obs.loan.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoanOfferTest {
    @Test
    void availabilityUsesInclusiveDateBoundsAndActiveFlag() {
        var offer = offer(true);
        assertFalse(offer.availableOn(LocalDate.of(2026, 9, 30)));
        assertTrue(offer.availableOn(LocalDate.of(2026, 10, 1)));
        assertTrue(offer.availableOn(LocalDate.of(2026, 10, 31)));
        assertFalse(offer.availableOn(LocalDate.of(2026, 11, 1)));
        assertFalse(offer(false).availableOn(LocalDate.of(2026, 10, 24)));
    }

    @Test
    void clientCannotChooseTermsOutsideTheBankOffer() {
        var offer = offer(true);
        var date = LocalDate.of(2026, 10, 24);
        assertThrows(IllegalArgumentException.class,
                () -> offer.validateTerms(terms("999", "UAH", 12, "18", RepaymentType.ANNUITY), date));
        assertThrows(IllegalArgumentException.class,
                () -> offer.validateTerms(terms("100001", "UAH", 12, "18", RepaymentType.ANNUITY), date));
        assertThrows(IllegalArgumentException.class,
                () -> offer.validateTerms(terms("1000", "EUR", 12, "18", RepaymentType.ANNUITY), date));
        assertThrows(IllegalArgumentException.class,
                () -> offer.validateTerms(terms("1000", "UAH", 61, "18", RepaymentType.ANNUITY), date));
        assertThrows(IllegalArgumentException.class,
                () -> offer.validateTerms(terms("1000", "UAH", 12, "0", RepaymentType.ANNUITY), date));
        assertThrows(IllegalArgumentException.class,
                () -> offer.validateTerms(terms("1000", "UAH", 12, "18", RepaymentType.BULLET), date));
    }

    private static LoanOffer offer(boolean active) {
        return new LoanOffer(UUID.randomUUID(), "bank", "Business loan", LoanType.TERM_LOAN, "UAH",
                new BigDecimal("1000"), new BigDecimal("100000"), 1, 60, new BigDecimal("18"),
                RepaymentType.ANNUITY, "term-loan", "1", active,
                LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
    }

    private static LoanTerms terms(String amount, String currency, int term, String rate, RepaymentType repaymentType) {
        return new LoanTerms(new BigDecimal(amount), currency, term, new BigDecimal(rate), repaymentType,
                LocalDate.of(2026, 11, 30));
    }
}
