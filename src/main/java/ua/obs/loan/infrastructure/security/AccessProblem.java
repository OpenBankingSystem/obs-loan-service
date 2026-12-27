package ua.obs.loan.infrastructure.security;

/** Safe, stable error code suitable for both REST responses and audit records. */
public final class AccessProblem extends RuntimeException {
    private final int httpStatus;
    private final String code;

    public AccessProblem(int httpStatus, String code) {
        super(code);
        if (httpStatus < 400 || httpStatus > 599 || code == null || !code.matches("[A-Z_]{1,100}"))
            throw new IllegalArgumentException("Invalid access problem");
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public int httpStatus() { return httpStatus; }
    public String code() { return code; }
}
