package ua.obs.loan.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

class HttpSecurityConfigTest {
    private final LoanAccess access = mock(LoanAccess.class);
    private final Actor actor = new Actor(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "secret-token");

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void bearerIsAuthenticatedAndNeverSerializedOrPrinted() throws Exception {
        when(access.authenticate("secret-token")).thenReturn(actor);
        var request = customer(); request.addHeader("Authorization", "Bearer secret-token");
        var response = new MockHttpServletResponse();
        var invoked = new AtomicBoolean();
        new HttpSecurityConfig.LoanIdentityFilter(access, Set.of()).doFilter(request, response, (req, res) -> {
            assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isEqualTo(actor);
            invoked.set(true);
        });
        assertThat(invoked).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(JsonMapper.builder().build().writeValueAsString(actor)).doesNotContain("token", "secret-token");
        assertThat(actor.toString()).doesNotContain("secret-token");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test void ambiguousOrMalformedCredentialsAreRejectedBeforeAuthentication() throws Exception {
        var request = customer();
        request.addHeader("Authorization", "Bearer first"); request.addHeader("Authorization", "Bearer second");
        var response = new MockHttpServletResponse();
        new HttpSecurityConfig.LoanIdentityFilter(access, Set.of()).doFilter(request, response, (req, res) -> { throw new AssertionError(); });
        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(access);
        assertThat(Actor.validToken("token\r\nInjected: value")).isFalse();
        assertThat(Actor.validToken("a".repeat(8193))).isFalse();
    }

    @Test void authUnavailableCannotPassTheFilter() throws Exception {
        when(access.authenticate(anyString())).thenThrow(new IllegalStateException("upstream failure"));
        var request = customer(); request.addHeader("Authorization", "Bearer secret-token");
        var response = new MockHttpServletResponse();
        new HttpSecurityConfig.LoanIdentityFilter(access, Set.of()).doFilter(request, response, (req, res) -> { throw new AssertionError(); });
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).doesNotContain("secret-token", "upstream failure");
    }

    @Test void internalRoutesRequireActualTlsPeerCertificateAndAllowlistedUriSan() throws Exception {
        var filter = new HttpSecurityConfig.LoanIdentityFilter(access, Set.of("spiffe://obs/bank-integration"));
        var request = new MockHttpServletRequest(); request.setServletPath("/internal/v1/loan-agreements/id");
        request.addHeader("X-Workload-Identity", "spiffe://obs/bank-integration");
        var denied = new MockHttpServletResponse();
        filter.doFilter(request, denied, (req, res) -> { throw new AssertionError(); });
        assertThat(denied.getStatus()).isEqualTo(403);
        var certificate = mock(X509Certificate.class);
        when(certificate.getSubjectAlternativeNames()).thenReturn(List.of(List.of(6, "spiffe://obs/bank-integration")));
        request = new MockHttpServletRequest(); request.setServletPath("/internal/v1/loan-agreements/id"); request.setSecure(true);
        request.setAttribute("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate});
        var invoked = new AtomicBoolean();
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                    .extracting(Object::toString).containsExactly("LOAN_BANK");
            invoked.set(true);
        });
        assertThat(invoked).isTrue(); verify(certificate).checkValidity(); verifyNoInteractions(access);
    }

    private static MockHttpServletRequest customer() {
        var request = new MockHttpServletRequest(); request.setServletPath("/api/v1/loans/offers"); return request;
    }
}
