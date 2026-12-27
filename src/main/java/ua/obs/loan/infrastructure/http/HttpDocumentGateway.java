package ua.obs.loan.infrastructure.http;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import ua.obs.loan.application.port.DocumentGateway;
import ua.obs.loan.domain.*;

@Component
public class HttpDocumentGateway implements DocumentGateway {
    private final SecureRemote remote;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Autowired
    public HttpDocumentGateway(ObjectMapper json,@Value("${loan.documents.base-url:}") String url,
            @Value("${loan.documents.certificate:}") String certificate,@Value("${loan.documents.private-key:}") String key,
            @Value("${loan.documents.ca:}") String ca,@Value("${loan.documents.timeout-ms:5000}") long timeout) {
        this.json=json; remote=new SecureRemote(url,certificate,key,ca,timeout);
    }
    HttpDocumentGateway(ObjectMapper json,SecureRemote remote) { this.json=json; this.remote=remote; }
    @Override public Document generate(LoanApplication application) {
        LoanOffer offer=application.offerSnapshot(); LoanTerms terms=application.terms();
        Map<String,String> data=new TreeMap<>();
        data.put("productCode",offer.id().toString()); data.put("productName",offer.name()); data.put("bankCode",offer.bankCode());
        data.put("amount",terms.principal().toPlainString()); data.put("currency",terms.currency()); data.put("termMonths",String.valueOf(terms.termMonths()));
        data.put("annualInterestRate",terms.annualInterestRate().toPlainString()); data.put("repaymentScheme",terms.repaymentType().name());
        data.put("firstPaymentDate",terms.firstPaymentDate().toString()); data.put("repaymentAccountId",application.repaymentAccountId().toString());
        data.put("paymentSchedule",json.writeValueAsString(PaymentSchedule.calculate(terms)));
        var body=Map.of("clientId",application.clientId(),"applicationId",application.id(),"applicationRevision",1,
                "loanType",offer.loanType().name(),"templateCode",offer.documentTemplateCode(),"templateVersion",Integer.parseInt(offer.documentTemplateVersion()),
                "applicantUserId",application.userId(),"data",data);
        return read(remote.call("POST","/internal/v1/documents",json.writeValueAsBytes(body),Map.of("Idempotency-Key","loan-document:"+application.id()+":1")));
    }
    @Override public Document requestSigning(LoanApplication a,UUID id) {
        return read(remote.call("POST",path(a.clientId(),id,"/signing-requests"),new byte[0],Map.of("Idempotency-Key","loan-signing:"+a.id()+":"+id)));
    }
    @Override public Document sign(LoanApplication a,UUID id,UUID keyId,String signature,String token,String key) {
        return read(remote.call("POST",path(a.clientId(),id,"/signatures"),json.writeValueAsBytes(Map.of("keyId",keyId,"signatureBase64",signature)),
                Map.of("Authorization","Bearer "+token,"Idempotency-Key",key)));
    }
    @Override public Document evidence(LoanApplication a,UUID id) { return read(remote.call("GET",path(a.clientId(),id,"/evidence"),null,Map.of())); }
    @Override public byte[] content(UUID clientId,UUID id) { return remote.call("GET",path(clientId,id,"/content"),null,Map.of("Accept","text/html")); }
    private Document read(byte[] bytes) { return json.readValue(bytes,Document.class); }
    private static String path(UUID clientId,UUID id,String suffix) { return "/internal/v1/documents/"+id+suffix+"?clientId="+clientId; }
}
