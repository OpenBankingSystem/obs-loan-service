package ua.obs.loan.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.google.protobuf.Timestamp;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.StreamObserver;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import ua.obs.loan.infrastructure.security.accesswire.*;
import ua.obs.loan.infrastructure.security.authwire.*;

class GrpcLoanAccessTest {
    private static final UUID USER = UUID.fromString("01991df1-1000-7000-8000-000000000001");
    private static final UUID PROFILE = UUID.fromString("01991df1-1000-7000-8000-000000000002");
    private static final UUID CLIENT = UUID.fromString("01991df1-1000-7000-8000-000000000003");
    private static final UUID SESSION = UUID.fromString("01991df1-1000-7000-8000-000000000004");
    private static final Instant NOW = Instant.parse("2026-10-08T10:00:00Z");
    private final AtomicReference<ResolveAccessContextRequest> authRequest = new AtomicReference<>();
    private final AtomicReference<CheckProfilePermissionRequest> permissionRequest = new AtomicReference<>();
    private final AtomicReference<ResolveAccessContextResponse> context = new AtomicReference<>(context(NOW));
    private final AtomicReference<ResolveProfileAccessResponse> membership = new AtomicReference<>(membership(CLIENT, NOW));
    private final AtomicReference<CheckProfilePermissionResponse> permission = new AtomicReference<>(CheckProfilePermissionResponse
            .newBuilder().setAllowed(true).setEvaluatedAt(timestamp(NOW)).setPolicyRevision("1").build());
    private Server server;
    private ManagedChannel channel;
    private GrpcLoanAccess access;

    private void start() throws Exception {
        server = NettyServerBuilder.forPort(0).addService(new AccessContextServiceGrpc.AccessContextServiceImplBase() {
            @Override public void resolveAccessContext(ResolveAccessContextRequest request, StreamObserver<ResolveAccessContextResponse> observer) {
                authRequest.set(request);
                if (context.get() == null) { observer.onError(Status.UNAUTHENTICATED.asRuntimeException()); return; }
                observer.onNext(context.get()); observer.onCompleted();
            }
        }).addService(new CorporateProfileAccessServiceGrpc.CorporateProfileAccessServiceImplBase() {
            @Override public void resolveProfileAccess(ResolveProfileAccessRequest request, StreamObserver<ResolveProfileAccessResponse> observer) {
                observer.onNext(membership.get()); observer.onCompleted();
            }
            @Override public void checkProfilePermission(CheckProfilePermissionRequest request, StreamObserver<CheckProfilePermissionResponse> observer) {
                permissionRequest.set(request);
                if (request.getResourceType().isEmpty()!=request.getResourceId().isEmpty()) { observer.onError(Status.INVALID_ARGUMENT.asRuntimeException()); return; }
                observer.onNext(permission.get()); observer.onCompleted();
            }
        }).build().start();
        channel = NettyChannelBuilder.forAddress("localhost", server.getPort()).usePlaintext().build();
        access = new GrpcLoanAccess(channel, channel, Clock.fixed(NOW, ZoneOffset.UTC), 1500);
    }

    @AfterEach void close() {
        if (access != null) access.close();
        if (channel != null) channel.shutdownNow();
        if (server != null) server.shutdownNow();
    }

    @Test void resolvesAuthContextAndPassesExactResourceScopeToCurrentAccessPolicy() throws Exception {
        start();
        var actor = access.authenticate("corporate-token");
        assertThat(actor.userId()).isEqualTo(USER);
        assertThat(actor.profileId()).isEqualTo(PROFILE);
        assertThat(actor.clientId()).isEqualTo(CLIENT);
        assertThat(authRequest.get().getExpectedAudience()).isEqualTo("obs-corporate-api");
        access.require(actor, "LOANS_SIGN", "APPROVE", "LOAN_APPLICATION", "application-id");
        assertThat(permissionRequest.get().getLegalEntityId()).isEqualTo(CLIENT.toString());
        assertThat(permissionRequest.get().getFeatureCode()).isEqualTo("LOANS_SIGN");
        assertThat(permissionRequest.get().getResourceType()).isEqualTo("LOAN_APPLICATION");
        assertThat(permissionRequest.get().getResourceId()).isEqualTo("application-id");
    }

    @Test void entityScopeOmitsBothResourceFieldsForCreateAndLists() throws Exception {
        start(); var actor=access.authenticate("token");
        access.require(actor,"LOANS_CREATE","CREATE","LOAN_APPLICATION","");
        assertThat(permissionRequest.get().getResourceType()).isEmpty();
        assertThat(permissionRequest.get().getResourceId()).isEmpty();
    }

    @Test void rejectsStaleOrMalformedAuthContextAndInvalidToken() throws Exception {
        start();
        context.set(context(NOW.minusSeconds(31)));
        assertProblem(() -> access.authenticate("token"), 503, "INVALID_ACCESS_CONTEXT");
        context.set(context(NOW).toBuilder().setUserId("00000000-0000-4000-8000-000000000001").build());
        assertProblem(() -> access.authenticate("token"), 503, "INVALID_ACCESS_CONTEXT");
        assertProblem(() -> access.authenticate("token with spaces"), 401, "INVALID_ACCESS_TOKEN");
        context.set(null);
        assertProblem(() -> access.authenticate("token"), 401, "INVALID_ACCESS_TOKEN");
    }

    @Test void foreignMembershipAndMissingDecisionEvidenceCannotGrantPermission() throws Exception {
        start();
        Actor actor = access.authenticate("token");
        membership.set(membership(USER, NOW));
        assertProblem(() -> access.require(actor, "LOANS_SIGN", "APPROVE", "LOAN_APPLICATION", "id"), 403, "ACCESS_DENIED");
        assertThat(permissionRequest.get()).isNull();
        membership.set(membership(CLIENT, NOW));
        permission.set(CheckProfilePermissionResponse.newBuilder().setAllowed(true).build());
        assertProblem(() -> access.require(actor, "LOANS_SIGN", "APPROVE", "LOAN_APPLICATION", "id"), 503, "INVALID_ACCESS_DECISION");
        permission.set(CheckProfilePermissionResponse.newBuilder().setAllowed(false).build());
        assertProblem(() -> access.require(actor, "LOANS_SIGN", "APPROVE", "LOAN_APPLICATION", "id"), 403, "ACCESS_DENIED");
    }

    private static ResolveAccessContextResponse context(Instant at) {
        return ResolveAccessContextResponse.newBuilder().setUserId(USER.toString()).setSessionId(SESSION.toString())
                .setProfileId(PROFILE.toString()).setLegalEntityId(CLIENT.toString()).setAssurancePolicy("BASE_MFA")
                .setEvaluatedAt(timestamp(at)).build();
    }
    private static ResolveProfileAccessResponse membership(UUID company, Instant at) {
        return ResolveProfileAccessResponse.newBuilder().setAllowed(true).setUserId(USER.toString()).setProfileId(PROFILE.toString())
                .setLegalEntityId(company.toString()).setPolicyRevision("1").setEvaluatedAt(timestamp(at)).build();
    }
    private static Timestamp timestamp(Instant value) {
        return Timestamp.newBuilder().setSeconds(value.getEpochSecond()).setNanos(value.getNano()).build();
    }
    private static void assertProblem(Runnable action, int status, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AccessProblem.class, problem -> {
            assertThat(problem.httpStatus()).isEqualTo(status); assertThat(problem.code()).isEqualTo(code);
        });
    }
}
