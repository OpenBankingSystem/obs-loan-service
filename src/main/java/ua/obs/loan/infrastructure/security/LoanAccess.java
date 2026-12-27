package ua.obs.loan.infrastructure.security;

public interface LoanAccess {
    Actor authenticate(String token);
    void require(Actor actor, String feature, String action, String resourceType, String resourceId);
}
