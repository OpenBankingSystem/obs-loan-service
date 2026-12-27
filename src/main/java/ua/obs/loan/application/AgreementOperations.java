package ua.obs.loan.application;

import ua.obs.loan.domain.LoanAgreement;
import java.time.*;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.infrastructure.account.AccountsGateway;
import ua.obs.loan.infrastructure.security.Actor;
import ua.obs.loan.infrastructure.security.LoanAccess;
import ua.obs.loan.application.port.AgreementStore;

@Service
public class AgreementOperations {
    public record CalendarEntry(UUID agreementId,String agreementNumber,String currency,int installmentNumber,LocalDate dueDate,
            java.math.BigDecimal principal,java.math.BigDecimal interest,java.math.BigDecimal fees,java.math.BigDecimal paidAmount,
            java.math.BigDecimal remainingAmount,String state) {}
    private final AgreementStore agreements;
    private final LoanAccess access;
    private final AccountsGateway accounts;
    private final Clock clock;
    public AgreementOperations(AgreementStore agreements,LoanAccess access,AccountsGateway accounts,Clock clock) {
        this.agreements=agreements; this.access=access; this.accounts=accounts; this.clock=clock;
    }
    public LoanAgreement sync(LoanAgreement agreement) { return agreements.sync(agreement); }
    public Page<LoanAgreement> list(Actor actor,int page,int size) {
        require(actor,null); OfferOperations.checkPage(page,size);
        var result=agreements.list(actor.clientId(),page,size);
        result.forEach(a -> { require(actor,a.id()); checkAccounts(actor,a); }); return result;
    }
    public LoanAgreement get(Actor actor,UUID id) {
        require(actor,id);
        var result=agreements.get(actor.clientId(),id).orElseThrow(() -> new LoanProblem(404,"AGREEMENT_NOT_FOUND"));
        checkAccounts(actor,result); return result;
    }
    public List<CalendarEntry> calendar(Actor actor,LocalDate from,LocalDate to) { return calendar(actor,from,to,null); }
    public List<CalendarEntry> calendar(Actor actor,LocalDate from,LocalDate to,UUID agreementId) {
        require(actor,null);
        if (from==null || to==null || to.isBefore(from) || to.isAfter(from.plusYears(2))) throw new LoanProblem(400,"INVALID_CALENDAR_RANGE");
        var values=agreementId==null ? agreements.calendarAgreements(actor.clientId()) : List.of(get(actor,agreementId));
        if (values.size()>200) throw new LoanProblem(422,"CALENDAR_REQUIRES_AGREEMENT_FILTER");
        var result=new ArrayList<CalendarEntry>();
        for (var agreement:values) { require(actor,agreement.id()); checkAccounts(actor,agreement);
            for (var installment:agreement.installments()) if (!installment.dueDate().isBefore(from) && !installment.dueDate().isAfter(to)) {
                String state=installment.remainingAmount().signum()==0?"PAID":installment.dueDate().isBefore(LocalDate.now(clock))?"OVERDUE":"SCHEDULED";
                result.add(new CalendarEntry(agreement.id(),agreement.agreementNumber(),agreement.currency(),installment.number(),installment.dueDate(),
                        installment.principal(),installment.interest(),installment.fees(),installment.paidAmount(),installment.remainingAmount(),state));
            }
        }
        result.sort(Comparator.comparing(CalendarEntry::dueDate).thenComparing(CalendarEntry::agreementId).thenComparing(CalendarEntry::installmentNumber)); return List.copyOf(result);
    }
    private void checkAccounts(Actor actor,LoanAgreement a) { for (var ref:a.accounts()) {
        if (a.loanType()==ua.obs.loan.domain.LoanType.OVERDRAFT && ref.role()==LoanAgreement.AccountRole.TRANSIT) accounts.requireRepaymentAccount(actor,ref.accountId(),a.currency());
        else accounts.requireLoanAccount(actor,ref.accountId(),a.currency());
    } }
    private void require(Actor actor,UUID id) { access.require(actor,"LOANS_READ","READ","LOAN_AGREEMENT",id==null?"":id.toString()); }
}
