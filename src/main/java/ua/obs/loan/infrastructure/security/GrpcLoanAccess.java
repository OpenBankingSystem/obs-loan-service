package ua.obs.loan.infrastructure.security;

import com.google.protobuf.Timestamp;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import jakarta.annotation.PreDestroy;
import java.io.File;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import ua.obs.loan.infrastructure.security.accesswire.CheckProfilePermissionRequest;
import ua.obs.loan.infrastructure.security.accesswire.CorporateProfileAccessServiceGrpc;
import ua.obs.loan.infrastructure.security.accesswire.ResolveProfileAccessRequest;
import ua.obs.loan.infrastructure.security.authwire.AccessContextServiceGrpc;
import ua.obs.loan.infrastructure.security.authwire.ResolveAccessContextRequest;

/** Uses the owning Auth and Access contracts; every operation rechecks current membership and policy. */
@Component
public final class GrpcLoanAccess implements LoanAccess {
    private final ManagedChannel auth;
    private final ManagedChannel access;
    private final Clock clock;
    private final long deadlineMs;

    @Autowired
    public GrpcLoanAccess(SecurityDependencyProperties properties, Clock clock) {
        this.clock = clock;
        deadlineMs = properties.deadlineMs();
        auth = channel(properties.auth(), properties);
        try { access = channel(properties.access(), properties); }
        catch (RuntimeException exception) { if (auth != null) auth.shutdownNow(); throw exception; }
    }

    GrpcLoanAccess(ManagedChannel auth, ManagedChannel access, Clock clock, long deadlineMs) {
        this.auth = auth; this.access = access; this.clock = clock; this.deadlineMs = deadlineMs;
    }

    @Override public Actor authenticate(String token) {
        if (!Actor.validToken(token)) throw new AccessProblem(401, "INVALID_ACCESS_TOKEN");
        if (auth == null) throw unavailable();
        try {
            var result = AccessContextServiceGrpc.newBlockingStub(auth).withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
                    .resolveAccessContext(ResolveAccessContextRequest.newBuilder().setAccessToken(token)
                            .setExpectedAudience("obs-corporate-api").build());
            fresh(result.hasEvaluatedAt(), result.getEvaluatedAt());
            policy(result.getAssurancePolicy());
            identifier(result.getSessionId());
            return new Actor(identifier(result.getUserId()), identifier(result.getProfileId()),
                    identifier(result.getLegalEntityId()), token);
        } catch (StatusRuntimeException exception) {
            if (exception.getStatus().getCode() == Status.Code.UNAUTHENTICATED)
                throw new AccessProblem(401, "INVALID_ACCESS_TOKEN");
            throw unavailable();
        } catch (IllegalArgumentException exception) { throw new AccessProblem(503, "INVALID_ACCESS_CONTEXT"); }
    }

    @Override public void require(Actor actor, String feature, String action, String resourceType, String resourceId) {
        if (actor == null) throw new AccessProblem(401, "AUTHENTICATION_REQUIRED");
        if (access == null) throw unavailable();
        try {
            var membership = CorporateProfileAccessServiceGrpc.newBlockingStub(access)
                    .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS).resolveProfileAccess(
                            ResolveProfileAccessRequest.newBuilder().setUserId(actor.userId().toString())
                                    .setProfileId(actor.profileId().toString()).build());
            if (!membership.getAllowed() || !actor.userId().toString().equals(membership.getUserId())
                    || !actor.profileId().toString().equals(membership.getProfileId())
                    || !actor.clientId().toString().equals(membership.getLegalEntityId()))
                throw new AccessProblem(403, "ACCESS_DENIED");
            fresh(membership.hasEvaluatedAt(), membership.getEvaluatedAt());
            policy(membership.getPolicyRevision());
            var permission = CorporateProfileAccessServiceGrpc.newBlockingStub(access)
                    .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS).checkProfilePermission(
                            CheckProfilePermissionRequest.newBuilder().setUserId(actor.userId().toString())
                                    .setProfileId(actor.profileId().toString()).setLegalEntityId(actor.clientId().toString())
                                    .setFeatureCode(feature).setAction(action).setResourceType(resourceId==null || resourceId.isEmpty() ? "" : resourceType)
                                    .setResourceId(resourceId==null ? "" : resourceId).build());
            if (!permission.getAllowed()) throw new AccessProblem(403, "ACCESS_DENIED");
            fresh(permission.hasEvaluatedAt(), permission.getEvaluatedAt());
            policy(permission.getPolicyRevision());
        } catch (StatusRuntimeException exception) { throw unavailable(); }
        catch (IllegalArgumentException exception) { throw new AccessProblem(503, "INVALID_ACCESS_DECISION"); }
    }

    private void fresh(boolean present, Timestamp timestamp) {
        if (!present || timestamp.getSeconds() < -62_135_596_800L || timestamp.getSeconds() > 253_402_300_799L
                || timestamp.getNanos() < 0 || timestamp.getNanos() > 999_999_999)
            throw new IllegalArgumentException("Invalid decision timestamp");
        Instant evaluatedAt = Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
        Instant now = clock.instant();
        if (evaluatedAt.isBefore(now.minusSeconds(30)) || evaluatedAt.isAfter(now.plusSeconds(5)))
            throw new IllegalArgumentException("Stale decision timestamp");
    }

    private static void policy(String value) {
        if (value.isBlank() || value.length() > 128 || value.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid decision evidence");
    }

    private static UUID identifier(String value) {
        UUID id = UUID.fromString(value);
        if (id.version() != 7 || id.variant() != 2 || !id.toString().equals(value))
            throw new IllegalArgumentException("Auth identifiers must be canonical UUID v7");
        return id;
    }

    private static ManagedChannel channel(String address, SecurityDependencyProperties properties) {
        if (!SecurityDependencyProperties.present(address)) return null;
        try {
            var tls = GrpcSslContexts.forClient().trustManager(new File(properties.ca()))
                    .keyManager(new File(properties.certificate()), new File(properties.privateKey())).build();
            return NettyChannelBuilder.forTarget(address).sslContext(tls).maxInboundMessageSize(16_384).build();
        } catch (Exception exception) { throw new IllegalStateException("Invalid Auth/Access mTLS configuration", exception); }
    }

    private static AccessProblem unavailable() { return new AccessProblem(503, "ACCESS_SERVICE_UNAVAILABLE"); }
    @PreDestroy public void close() {
        if (auth != null) auth.shutdownNow();
        if (access != null) access.shutdownNow();
    }
}
