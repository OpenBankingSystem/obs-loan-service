package ua.obs.loan.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Locale;

final class DomainChecks {
    private DomainChecks() {
    }

    static <T> T required(T value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value;
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    static String text(String value, String name, int maxLength) {
        var result = required(value, name).trim();
        require(!result.isEmpty() && result.length() <= maxLength,
                name + " must contain 1 to " + maxLength + " characters");
        return result;
    }

    static String currency(String value) {
        var result = text(value, "currency", 3).toUpperCase(Locale.ROOT);
        try {
            require(Currency.getInstance(result).getDefaultFractionDigits() >= 0,
                    "Currency must have defined monetary minor units");
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unsupported currency: " + result, exception);
        }
        return result;
    }

    static int scale(String currency) {
        return Currency.getInstance(currency).getDefaultFractionDigits();
    }

    static BigDecimal amount(BigDecimal value, String currency, String name) {
        required(value, name);
        require(value.signum() > 0, name + " must be positive");
        require(value.precision() <= 19 && (long) value.precision() - value.scale() <= 19 - scale(currency)
                        && value.scale() <= 19,
                name + " exceeds supported monetary precision");
        try {
            return value.setScale(scale(currency), RoundingMode.UNNECESSARY);
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(name + " must respect currency minor units", exception);
        }
    }

    static BigDecimal rate(BigDecimal value) {
        required(value, "annualInterestRate");
        require(value.signum() >= 0 && value.compareTo(new BigDecimal("1000")) <= 0,
                "annualInterestRate must be between 0 and 1000 percent");
        require(value.precision() <= 12 && value.scale() <= 8,
                "annualInterestRate exceeds supported precision");
        return value.stripTrailingZeros();
    }

    static int term(int value) {
        require(value > 0 && value <= 600, "termMonths must be between 1 and 600");
        return value;
    }
}
