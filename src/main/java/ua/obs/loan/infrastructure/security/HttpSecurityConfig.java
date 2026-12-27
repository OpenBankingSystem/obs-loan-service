package ua.obs.loan.infrastructure.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({SecurityDependencyProperties.class, LoanSecurityProperties.class})
public class HttpSecurityConfig {
    @Bean
    SecurityFilterChain loanHttpChain(HttpSecurity http, LoanAccess access, LoanSecurityProperties properties) throws Exception {
        return http.csrf(value -> value.disable()).cors(value -> value.disable())
                .sessionManagement(value -> value.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(value -> value.disable()).formLogin(value -> value.disable())
                .httpBasic(value -> value.disable()).logout(value -> value.disable()).headers(Customizer.withDefaults())
                .authorizeHttpRequests(value -> value
                        .requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                        .requestMatchers("/api/v1/loans", "/api/v1/loans/**").authenticated()
                        .requestMatchers("/internal/v1/loan-offers", "/internal/v1/loan-offers/**",
                                "/internal/v1/loan-agreements", "/internal/v1/loan-agreements/**").hasAuthority("LOAN_BANK")
                        .anyRequest().denyAll())
                .exceptionHandling(value -> value
                        .authenticationEntryPoint((request, response, exception) -> error(response, 401, "AUTHENTICATION_REQUIRED"))
                        .accessDeniedHandler((request, response, exception) -> error(response, 403, "ACCESS_DENIED")))
                .addFilterBefore(new LoanIdentityFilter(access, properties.bankWorkloads()), AnonymousAuthenticationFilter.class).build();
    }

    private static void error(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        if (status == 401) response.setHeader("WWW-Authenticate", "Bearer");
        response.getWriter().write("{\"code\":\"" + code + "\"}");
    }

    static final class LoanIdentityFilter extends OncePerRequestFilter {
        private final LoanAccess access;
        private final Set<String> bankWorkloads;
        LoanIdentityFilter(LoanAccess access, Set<String> bankWorkloads) { this.access = access; this.bankWorkloads = bankWorkloads; }

        @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String path = request.getServletPath();
            boolean customer = path.equals("/api/v1/loans") || path.startsWith("/api/v1/loans/");
            boolean bank = path.equals("/internal/v1/loan-offers") || path.startsWith("/internal/v1/loan-offers/")
                    || path.equals("/internal/v1/loan-agreements") || path.startsWith("/internal/v1/loan-agreements/");
            if (!customer && !bank) { chain.doFilter(request, response); return; }
            response.setHeader("Cache-Control", "no-store");
            if (request.getContentLengthLong()>4L*1024*1024) { error(response,413,"REQUEST_TOO_LARGE"); return; }
            try {
                Object principal;
                List<SimpleGrantedAuthority> authorities;
                if (bank) {
                    principal = bankIdentity(request);
                    authorities = List.of(new SimpleGrantedAuthority("LOAN_BANK"));
                } else {
                    var headers = Collections.list(request.getHeaders("Authorization"));
                    if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
                        throw new AccessProblem(401, "AUTHENTICATION_REQUIRED");
                    String token = headers.getFirst().substring(7);
                    if (!Actor.validToken(token)) throw new AccessProblem(401, "INVALID_ACCESS_TOKEN");
                    principal = access.authenticate(token);
                    if (principal == null) throw new AccessProblem(503, "INVALID_ACCESS_CONTEXT");
                    authorities = List.of();
                }
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
                SecurityContextHolder.setContext(context);
            } catch (AccessProblem problem) { error(response, problem.httpStatus(), problem.code()); return; }
            catch (RuntimeException exception) { error(response, 503, "AUTHENTICATION_UNAVAILABLE"); return; }
            try { chain.doFilter(request, response); }
            finally { SecurityContextHolder.clearContext(); }
        }

        private String bankIdentity(HttpServletRequest request) {
            // This attribute is populated by the servlet container after the TLS peer chain is verified.
            // Deployment must configure client-auth=want/need and the trusted client CA at the TLS listener.
            if (!request.isSecure() || !(request.getAttribute("jakarta.servlet.request.X509Certificate") instanceof X509Certificate[] certificates)
                    || certificates.length == 0) throw new AccessProblem(403, "BANK_WORKLOAD_DENIED");
            try {
                certificates[0].checkValidity();
                var names = certificates[0].getSubjectAlternativeNames();
                var identities=new java.util.TreeSet<String>();
                if (names != null) for (var name : names) {
                    if (name.size()==2 && Integer.valueOf(6).equals(name.getFirst()) && name.get(1) instanceof String uri) identities.add(uri);
                }
                if (identities.size()==1 && bankWorkloads.contains(identities.first())) return identities.first();
            } catch (java.security.cert.CertificateException exception) { throw new AccessProblem(403, "BANK_WORKLOAD_DENIED"); }
            throw new AccessProblem(403, "BANK_WORKLOAD_DENIED");
        }
    }
}
