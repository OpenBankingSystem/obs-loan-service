package ua.obs.loan.domain;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import ua.obs.loan.domain.LoanType;

/** Authoritative bank agreement and schedule. Account records remain in Accounts. */
public record LoanAgreement(UUID id,UUID clientId,String providerCode,String externalLoanId,String agreementNumber,
        LoanType loanType,String currency,Status status,long bankRevision,List<AccountReference> accounts,
        List<Installment> installments,Instant syncedAt) {
    public enum Status { ACTIVE, CLOSED }
    public enum AccountRole { TRANSIT, PRINCIPAL_DUE, INTEREST_DUE, PRINCIPAL_OVERDUE, INTEREST_OVERDUE }
    public record AccountReference(UUID accountId,AccountRole role) {
        public AccountReference { Objects.requireNonNull(accountId); Objects.requireNonNull(role); }
    }
    public record Installment(int number,LocalDate dueDate,BigDecimal principal,BigDecimal interest,BigDecimal fees,BigDecimal paidAmount) {
        public Installment {
            if (number<1 || dueDate==null || principal==null || interest==null || fees==null || paidAmount==null
                    || principal.signum()<0 || interest.signum()<0 || fees.signum()<0 || paidAmount.signum()<0
                    || paidAmount.compareTo(principal.add(interest).add(fees))>0) throw new IllegalArgumentException("INVALID_BANK_INSTALLMENT");
        }
        public BigDecimal totalAmount() { return principal.add(interest).add(fees); }
        public BigDecimal remainingAmount() { return totalAmount().subtract(paidAmount); }
    }
    public LoanAgreement {
        Objects.requireNonNull(id); Objects.requireNonNull(clientId); Objects.requireNonNull(loanType); Objects.requireNonNull(status); Objects.requireNonNull(syncedAt);
        if (providerCode==null || !providerCode.matches("[A-Za-z0-9_.-]{1,64}") || externalLoanId==null || externalLoanId.isBlank() || externalLoanId.length()>100
                || agreementNumber==null || agreementNumber.isBlank() || agreementNumber.length()>200 || bankRevision<1
                || currency==null || !currency.matches("[A-Z]{3}") || accounts==null || accounts.isEmpty() || accounts.size()>10
                || installments==null || installments.size()>1200) throw new IllegalArgumentException("INVALID_LOAN_AGREEMENT");
        int scale=Currency.getInstance(currency).getDefaultFractionDigits();
        if (scale<0) throw new IllegalArgumentException("INVALID_CURRENCY");
        accounts=List.copyOf(accounts); installments=List.copyOf(installments);
        var roles=new HashSet<AccountRole>(); var numbers=new HashSet<Integer>(); LocalDate previous=null;
        for (var account:accounts) if (!roles.add(account.role())) throw new IllegalArgumentException("DUPLICATE_ACCOUNT_ROLE");
        for (var installment:installments) {
            if (!numbers.add(installment.number()) || previous!=null && installment.dueDate().isBefore(previous)) throw new IllegalArgumentException("INVALID_SCHEDULE_ORDER");
            for (var amount:List.of(installment.principal(),installment.interest(),installment.fees(),installment.paidAmount())) {
                if (amount.precision()-amount.scale()>19) throw new IllegalArgumentException("INVALID_BANK_AMOUNT");
                amount.setScale(scale,java.math.RoundingMode.UNNECESSARY);
            }
            previous=installment.dueDate();
        }
    }
}
