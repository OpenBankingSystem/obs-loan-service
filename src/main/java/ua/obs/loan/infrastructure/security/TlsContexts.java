package ua.obs.loan.infrastructure.security;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.List;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** Standard PEM client identity and trust roots; server hostname verification remains enabled. */
public final class TlsContexts {
    private TlsContexts() {}
    public static SSLContext create(String certificatePath, String privateKeyPath, String caPath) {
        try {
            var factory = CertificateFactory.getInstance("X.509");
            java.util.Collection<? extends java.security.cert.Certificate> certificates;
            try (var input = Files.newInputStream(Path.of(certificatePath))) { certificates = factory.generateCertificates(input); }
            if (certificates.isEmpty()) throw new IllegalArgumentException("Empty client certificate chain");
            String pem = Files.readString(Path.of(privateKeyPath), StandardCharsets.US_ASCII);
            if (!pem.contains("-----BEGIN PRIVATE KEY-----")) throw new IllegalArgumentException("Client key must be unencrypted PKCS#8 PEM");
            byte[] bytes = Base64.getMimeDecoder().decode(pem.replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", ""));
            PrivateKey key = null;
            for (String algorithm : List.of("RSA", "EC", "Ed25519", "Ed448")) {
                try { key = KeyFactory.getInstance(algorithm).generatePrivate(new PKCS8EncodedKeySpec(bytes)); break; }
                catch (java.security.GeneralSecurityException ignored) { /* Try the next supported key algorithm. */ }
            }
            if (key == null) throw new IllegalArgumentException("Unsupported client key");
            var keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
            keyStore.load(null);
            keyStore.setKeyEntry("loan-client", key, new char[0], certificates.toArray(java.security.cert.Certificate[]::new));
            var keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(keyStore, new char[0]);
            var trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
            trustStore.load(null);
            try (var input = Files.newInputStream(Path.of(caPath))) {
                int index = 0;
                for (var certificate : factory.generateCertificates(input)) trustStore.setCertificateEntry("ca-" + index++, certificate);
                if (index == 0) throw new IllegalArgumentException("Empty dependency CA");
            }
            var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(trustStore);
            var context = SSLContext.getInstance("TLS");
            context.init(keys.getKeyManagers(), trust.getTrustManagers(), null);
            return context;
        } catch (Exception exception) { throw new IllegalStateException("Invalid dependency mTLS configuration", exception); }
    }

}
