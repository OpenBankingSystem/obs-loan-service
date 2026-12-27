package ua.obs.loan.infrastructure.account;

import java.util.UUID;
import ua.obs.loan.infrastructure.security.Actor;

/** Account owns every account; Loan retains only account identifiers and their agreement roles. */
public interface AccountsGateway {
    void requireRepaymentAccount(Actor actor, UUID accountId, String currency);
    void requireLoanAccount(Actor actor, UUID accountId, String currency);
}
