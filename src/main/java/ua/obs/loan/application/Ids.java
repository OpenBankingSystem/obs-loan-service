package ua.obs.loan.application;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class Ids {
    private Ids() {}
    public static UUID next() {
        long timestamp = System.currentTimeMillis();
        return new UUID((timestamp << 16) | 0x7000L | (ThreadLocalRandom.current().nextLong() & 0xfffL),
                (ThreadLocalRandom.current().nextLong() & 0x3fffffffffffffffL) | 0x8000000000000000L);
    }
    public static String idempotency(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_.:-]{1,128}")) throw new LoanProblem(400, "INVALID_IDEMPOTENCY_KEY");
        return value;
    }
}
