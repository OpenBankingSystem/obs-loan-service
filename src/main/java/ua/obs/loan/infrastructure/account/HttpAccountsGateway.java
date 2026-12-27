package ua.obs.loan.infrastructure.account;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import ua.obs.loan.infrastructure.security.AccessProblem;
import ua.obs.loan.infrastructure.security.Actor;
import ua.obs.loan.infrastructure.security.TlsContexts;

/** Reads the authoritative caller-visible Accounts API, forwarding the original verified bearer credential. */
@Component
public final class HttpAccountsGateway implements AccountsGateway {
    private final URI origin;
    private final HttpClient client;
    private final Duration timeout;
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired public HttpAccountsGateway(AccountsProperties properties) {
        origin = properties.baseUrl() == null || properties.baseUrl().isBlank() ? null : URI.create(properties.baseUrl());
        timeout = Duration.ofMillis(properties.timeoutMs());
        client = origin == null ? null : HttpClient.newBuilder().sslContext(TlsContexts.create(properties.certificate(), properties.privateKey(), properties.ca()))
                .connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    HttpAccountsGateway(URI origin, HttpClient client, Duration timeout) {
        this.origin = origin; this.client = client; this.timeout = timeout;
    }

    @Override public void requireRepaymentAccount(Actor actor, UUID accountId, String currency) {
        require(actor, accountId, currency, "CURRENT");
    }

    @Override public void requireLoanAccount(Actor actor, UUID accountId, String currency) {
        require(actor, accountId, currency, "LOAN");
    }

    private void require(Actor actor, UUID accountId, String currency, String type) {
        if (actor == null) throw new AccessProblem(401, "AUTHENTICATION_REQUIRED");
        if (accountId == null || currency == null || !currency.matches("[A-Z]{3}"))
            throw new AccessProblem(400, "INVALID_ACCOUNT_REFERENCE");
        if (client == null) throw unavailable();
        var request = HttpRequest.newBuilder(origin.resolve("/api/v1/accounts/" + accountId))
                .timeout(timeout).header("Accept", "application/json")
                .header("Authorization", "Bearer " + actor.token()).GET().build();
        try {
            var response = client.send(request, ignored -> new BoundedBodySubscriber(65_536));
            if (response.statusCode() == 401) throw new AccessProblem(401, "INVALID_ACCESS_TOKEN");
            if (response.statusCode() == 403 || response.statusCode() == 404)
                throw new AccessProblem(403, "ACCOUNT_ACCESS_DENIED");
            if (response.statusCode() != 200) throw unavailable();
            JsonNode account = json.readTree(response.body());
            var data = account.path("data");
            if (!accountId.toString().equals(account.path("id").asString())
                    || !actor.clientId().toString().equals(data.path("clientId").asString()))
                throw new AccessProblem(403, "ACCOUNT_ACCESS_DENIED");
            if (!currency.equals(data.path("currencyCode").asString())
                    || !("LOAN".equals(type) ? List.of("ACTIVE","BLOCKED","CLOSED").contains(data.path("status").asString()) : "ACTIVE".equals(data.path("status").asString()))
                    || !type.equals(data.path("bankAccountType").asString()))
                throw new AccessProblem(422, "INELIGIBLE_ACCOUNT");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException exception) { throw unavailable(); }
        catch (AccessProblem problem) { throw problem; }
        catch (RuntimeException exception) { throw new AccessProblem(503, "INVALID_ACCOUNT_RESPONSE"); }
    }

    private static AccessProblem unavailable() { return new AccessProblem(503, "ACCOUNTS_SERVICE_UNAVAILABLE"); }

    /** Limits the full response while retaining HttpRequest's deadline through body consumption. */
    static final class BoundedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private final int limit;
        private Flow.Subscription subscription;
        private long received;
        BoundedBodySubscriber(int limit) { this.limit = limit; }
        @Override public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        @Override public void onSubscribe(Flow.Subscription value) { subscription = value; delegate.onSubscribe(value); }
        @Override public void onNext(List<ByteBuffer> item) {
            for (var buffer : item) received += buffer.remaining();
            if (received > limit) { subscription.cancel(); delegate.onError(new IOException("Accounts response exceeds limit")); }
            else delegate.onNext(item);
        }
        @Override public void onError(Throwable throwable) { delegate.onError(throwable); }
        @Override public void onComplete() { delegate.onComplete(); }
    }
}
