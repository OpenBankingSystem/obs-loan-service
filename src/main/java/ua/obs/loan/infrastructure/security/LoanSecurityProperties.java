package ua.obs.loan.infrastructure.security;

import java.net.URI;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("loan.security")
public record LoanSecurityProperties(Set<String> bankWorkloads) {
    public LoanSecurityProperties {
        bankWorkloads = bankWorkloads == null ? Set.of() : Set.copyOf(bankWorkloads);
        for (var workload : bankWorkloads) {
            var uri = URI.create(workload);
            if (!"spiffe".equals(uri.getScheme()) || uri.getHost() == null || uri.getPath().isBlank()
                    || uri.getUserInfo() != null || uri.getPort() != -1 || uri.getQuery() != null || uri.getFragment() != null)
                throw new IllegalArgumentException("Bank workloads must be SPIFFE URI SAN identities");
        }
    }
}
