package ua.obs.loan.infrastructure.account;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import ua.obs.loan.application.Ids;
import ua.obs.loan.infrastructure.security.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HttpAccountsGatewayTest {
    private final HttpClient client=mock(HttpClient.class);
    private final Actor actor=new Actor(Ids.next(),Ids.next(),Ids.next(),"original-token");
    private final UUID accountId=Ids.next();
    private final HttpAccountsGateway gateway=new HttpAccountsGateway(URI.create("https://accounts.test"),client,Duration.ofSeconds(1));
    @Test void currentAccountMustBelongToClientAndMatchCurrency() throws Exception {
        response(actor.clientId(),"CURRENT","ACTIVE","UAH"); gateway.requireRepaymentAccount(actor,accountId,"UAH");
        var request=org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
        verify(client).send(request.capture(),any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().headers().firstValue("Authorization")).contains("Bearer original-token");
        assertThat(request.getValue().timeout()).contains(Duration.ofSeconds(1));
        assertThatThrownBy(() -> gateway.requireRepaymentAccount(actor,accountId,"EUR")).isInstanceOf(AccessProblem.class).hasMessage("INELIGIBLE_ACCOUNT");
    }
    @Test void foreignClientCannotBeUsedEvenWithMatchingAccountId() throws Exception {
        response(Ids.next(),"CURRENT","ACTIVE","UAH");
        assertThatThrownBy(() -> gateway.requireRepaymentAccount(actor,accountId,"UAH")).isInstanceOf(AccessProblem.class).hasMessage("ACCOUNT_ACCESS_DENIED");
    }
    @Test void closedLoanAccountsCanBeViewedButBlockedCurrentAccountsCannotRepay() throws Exception {
        response(actor.clientId(),"LOAN","CLOSED","UAH"); gateway.requireLoanAccount(actor,accountId,"UAH");
        response(actor.clientId(),"CURRENT","BLOCKED","UAH");
        assertThatThrownBy(() -> gateway.requireRepaymentAccount(actor,accountId,"UAH")).isInstanceOf(AccessProblem.class).hasMessage("INELIGIBLE_ACCOUNT");
    }
    @SuppressWarnings("unchecked") private void response(UUID clientId,String type,String status,String currency) throws Exception {
        HttpResponse<byte[]> response=mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(("{\"id\":\""+accountId+"\",\"data\":{\"clientId\":\""+clientId+"\",\"currencyCode\":\""+currency+"\",\"status\":\""+status+"\",\"bankAccountType\":\""+type+"\"}}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        doReturn(response).when(client).send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class));
    }
}
