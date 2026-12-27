package ua.obs.loan.application;

import java.time.Clock;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import ua.obs.loan.application.port.BankGateway;
import ua.obs.loan.application.port.SubmissionStore;

/** Durable at-least-once delivery. The bank must persist Idempotency-Key = application UUID. */
@Component
public class SubmissionRelay {
    private final SubmissionStore outbox;
    private final ApplicationOperations applications;
    private final BankGateway bank;
    private final TransactionTemplate tx;
    private final Clock clock;
    public SubmissionRelay(SubmissionStore outbox,ApplicationOperations applications,BankGateway bank,TransactionTemplate tx,Clock clock) {
        this.outbox=outbox; this.applications=applications; this.bank=bank; this.tx=tx; this.clock=clock;
    }
    @Scheduled(fixedDelayString="${loan.submission.poll-ms:5000}")
    public void relay() { for (UUID id:outbox.due(clock.instant())) deliver(id); }
    public void deliver(UUID id) {
        SubmissionStore.Delivery claimed=outbox.claim(id,clock.instant());
        if (claimed==null) return;
        try {
            var receipt=bank.submit(id,claimed.payload());
            tx.executeWithoutResult(status -> {
                if (outbox.completed(id)) return;
                applications.update(claimed.clientId(),id,current -> current.submitted(receipt.reference(),clock.instant()));
                outbox.complete(id);
            });
        } catch (RuntimeException failure) {
            outbox.failed(id,failure instanceof LoanProblem p?p.code():"BANK_DELIVERY_FAILED",clock.instant());
        }
    }
}
