package ua.obs.loan.infrastructure.http;

import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class HttpDocumentGatewayContractTest {
    @Test @SuppressWarnings("unchecked") void htmlDownloadUsesCorrectAcceptHeaderAndPreservesExactBytes() throws Exception {
        HttpClient client=mock(HttpClient.class); HttpResponse<byte[]> response=mock(HttpResponse.class);
        byte[] html="<!doctype html><html lang='uk'>Кредит</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        when(response.statusCode()).thenReturn(200); when(response.body()).thenReturn(html);
        doReturn(response).when(client).send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class));
        var gateway=new HttpDocumentGateway(JsonMapper.builder().build(),new SecureRemote("https://documents.test",client,Duration.ofSeconds(3)));
        assertThat(gateway.content(UUID.randomUUID(),UUID.randomUUID())).isEqualTo(html);
        var request=org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
        verify(client).send(request.capture(),any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().headers().allValues("Accept")).containsExactly("text/html");
    }
}
