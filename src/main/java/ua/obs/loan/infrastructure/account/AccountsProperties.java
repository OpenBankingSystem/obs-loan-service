package ua.obs.loan.infrastructure.account;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("loan.accounts")
public record AccountsProperties(String baseUrl, String certificate, String privateKey, String ca, Long timeoutMs) {
    public AccountsProperties {
        if (timeoutMs == null) timeoutMs = 1500L;
        if (timeoutMs < 100 || timeoutMs > 30_000) throw new IllegalArgumentException("Invalid Accounts timeout");
        boolean any = present(baseUrl) || present(certificate) || present(privateKey) || present(ca);
        if (any && (!present(baseUrl) || !present(certificate) || !present(privateKey) || !present(ca)))
            throw new IllegalArgumentException("Accounts requires HTTPS URL, client certificate, private key and CA together");
        if (present(baseUrl)) {
            var uri = URI.create(baseUrl);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null
                    || (!uri.getPath().isEmpty() && !uri.getPath().equals("/")))
                throw new IllegalArgumentException("Accounts URL must be an HTTPS origin");
            baseUrl = baseUrl.replaceAll("/+$", "");
        }
    }
    private static boolean present(String value) { return value != null && !value.isBlank(); }
}
