package ua.obs.loan.infrastructure.http;

import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.application.port.BankGateway;

@Component
public class HttpBankGateway implements BankGateway {
    private final SecureRemote remote;
    private final ObjectMapper json;
    public HttpBankGateway(ObjectMapper json,@Value("${loan.bank.base-url:}") String url,
            @Value("${loan.bank.certificate:}") String certificate,@Value("${loan.bank.private-key:}") String key,
            @Value("${loan.bank.ca:}") String ca,@Value("${loan.bank.timeout-ms:5000}") long timeout) {
        this.json=json; remote=new SecureRemote(url,certificate,key,ca,timeout);
    }
    @Override public Receipt submit(UUID applicationId,String payload) {
        byte[] bytes=remote.call("POST","/api/v1/loan-applications",payload.getBytes(java.nio.charset.StandardCharsets.UTF_8),Map.of("Idempotency-Key",applicationId.toString()));
        return json.readValue(bytes,Receipt.class);
    }
}
