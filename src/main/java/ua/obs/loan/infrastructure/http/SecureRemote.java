package ua.obs.loan.infrastructure.http;

import java.io.InputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import ua.obs.loan.application.LoanProblem;
import ua.obs.loan.infrastructure.security.TlsContexts;

/** HTTPS with explicit trust, a client identity, no redirects, bounded response and deadline. */
public final class SecureRemote {
    private static final int LIMIT=16*1024*1024;
    private final String baseUrl;
    private final HttpClient client;
    private final Duration timeout;
    public SecureRemote(String baseUrl,String certificate,String privateKey,String ca,long timeoutMs) {
        timeout=Duration.ofMillis(timeoutMs);
        if (timeoutMs<100 || timeoutMs>30000) throw new IllegalArgumentException("Invalid remote timeout");
        boolean any=present(baseUrl)||present(certificate)||present(privateKey)||present(ca);
        if (!any) { this.baseUrl=null; client=null; return; }
        if (!present(baseUrl)||!present(certificate)||!present(privateKey)||!present(ca)) throw new IllegalArgumentException("Remote URL and TLS material must be configured together");
        URI uri=URI.create(baseUrl);
        if (!"https".equals(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null
                || !uri.getPath().isEmpty() && !uri.getPath().equals("/")) throw new IllegalArgumentException("Remote URL must be an HTTPS origin");
        this.baseUrl=baseUrl.replaceAll("/+$","");
        client=HttpClient.newBuilder().sslContext(TlsContexts.create(certificate,privateKey,ca)).connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    SecureRemote(String baseUrl,HttpClient client,Duration timeout) { this.baseUrl=baseUrl; this.client=client; this.timeout=timeout; }
    public byte[] call(String method,String path,byte[] body,Map<String,String> headers) {
        if (client==null) throw new LoanProblem(503,"DEPENDENCY_NOT_CONFIGURED");
        if (!path.startsWith("/") || path.startsWith("//")) throw new IllegalArgumentException("Invalid remote path");
        var request=HttpRequest.newBuilder(URI.create(baseUrl+path)).timeout(timeout).header("Accept",headers.getOrDefault("Accept","application/json"))
                .method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(body));
        if (body!=null) request.header("Content-Type","application/json");
        headers.forEach((name,value) -> { if (!"Accept".equalsIgnoreCase(name)) request.header(name,value); });
        try {
            var response=client.send(request.build(),ignored -> new BoundedBodySubscriber(LIMIT));
            {
                byte[] bytes=response.body();
                if (bytes.length>LIMIT) throw new LoanProblem(502,"DEPENDENCY_RESPONSE_TOO_LARGE");
                int status=response.statusCode();
                if (status<200 || status>=300) {
                    if (status==409 || status==410 || status==422) throw new LoanProblem(409,"DEPENDENCY_PRECONDITION_FAILED");
                    if (status==403) throw new LoanProblem(403,"DEPENDENCY_ACCESS_DENIED");
                    throw new LoanProblem(503,"DEPENDENCY_REQUEST_FAILED");
                }
                return bytes;
            }
        } catch (InterruptedException exception) { Thread.currentThread().interrupt(); throw new LoanProblem(503,"DEPENDENCY_INTERRUPTED"); }
        catch (java.io.IOException exception) { throw new LoanProblem(503,"DEPENDENCY_UNAVAILABLE"); }
    }
    private static final class BoundedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate=HttpResponse.BodySubscribers.ofByteArray();
        private final long limit;
        private java.util.concurrent.Flow.Subscription subscription;
        private long received;
        BoundedBodySubscriber(long limit) { this.limit=limit; }
        @Override public java.util.concurrent.CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        @Override public void onSubscribe(java.util.concurrent.Flow.Subscription value) { subscription=value; delegate.onSubscribe(value); }
        @Override public void onNext(java.util.List<java.nio.ByteBuffer> buffers) {
            for (var buffer:buffers) received+=buffer.remaining();
            if (received>limit) { subscription.cancel(); delegate.onError(new java.io.IOException("Response exceeds limit")); }
            else delegate.onNext(buffers);
        }
        @Override public void onError(Throwable error) { delegate.onError(error); }
        @Override public void onComplete() { delegate.onComplete(); }
    }
    private static boolean present(String value) { return value!=null&&!value.isBlank(); }
}
