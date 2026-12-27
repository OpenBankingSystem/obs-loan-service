package ua.obs.loan.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("loan.security.dependencies")
public record SecurityDependencyProperties(String auth, String access, String certificate, String privateKey,
                                           String ca, Long deadlineMs) {
    public SecurityDependencyProperties {
        if (deadlineMs == null) deadlineMs = 1500L;
        if (deadlineMs < 100 || deadlineMs > 30_000) throw new IllegalArgumentException("Invalid security dependency deadline");
        boolean any = present(auth) || present(access) || present(certificate) || present(privateKey) || present(ca);
        if (any && (!present(auth) || !present(access) || !present(certificate) || !present(privateKey) || !present(ca)))
            throw new IllegalArgumentException("Configure Auth, Access and dependency mTLS material together");
    }

    static boolean present(String value) { return value != null && !value.isBlank(); }
}
