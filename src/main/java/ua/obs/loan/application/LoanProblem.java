package ua.obs.loan.application;

public final class LoanProblem extends RuntimeException {
    private final int status;
    private final String code;
    public LoanProblem(int status, String code) { super(code); this.status = status; this.code = code; }
    public int status() { return status; }
    public String code() { return code; }
}
