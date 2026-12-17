package yalla.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The Claude adapter against a local stand-in for the Messages API. No network and no key: the server
 * records what was sent and answers with a canned response.
 */
class ClaudeExtractionModelTest {

    static final String MODEL = "claude-opus-5-5";
    static final String OK_BODY = """
            {"id":"msg_test","type":"message","role":"assistant","model":"claude-opus-5-5",
             "content":[{"type":"text","text":"{\\"facts\\":[],\\"events\\":[],\\"tasks\\":[],\\"candidateActions\\":[]}"}],
             "stop_reason":"end_turn","stop_sequence":null,
             "usage":{"input_tokens":12,"output_tokens":7}}""";
    static final String ERROR_BODY = """
            {"type":"error","error":{"type":"api_error","message":"test failure"}}""";

    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicInteger hits = new AtomicInteger();
    private volatile int status = 200;
    private volatile String responseBody = OK_BODY;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsTheInstructionsAndSchemaAndNoTools() {
        ClaudeExtractionModel model = new ClaudeExtractionModel(client(), MODEL, 1024, breaker(5));

        model.reply("Extract the facts.", "<untrusted>\"Example\"</untrusted>");

        assertThat(lastBody.get())
                .contains("\"model\":\"" + MODEL + "\"")
                .contains("\"system\":\"Extract the facts.\"")
                .contains("json_schema")
                .contains("candidateActions")
                .doesNotContain("\"tools\"");
    }

    @Test
    void returnsTheTextAndTheProvidersTokenCounts() {
        ClaudeExtractionModel model = new ClaudeExtractionModel(client(), MODEL, 1024, breaker(5));

        ExtractionModel.ModelReply reply = model.reply("instructions", "content");

        assertThat(reply.text()).isEqualTo("{\"facts\":[],\"events\":[],\"tasks\":[],\"candidateActions\":[]}");
        assertThat(reply.inputTokens()).contains(12L);
        assertThat(reply.outputTokens()).contains(7L);
    }

    @Test
    void theBreakerOpensAfterRepeatedFailuresAndSendsNothingWhileOpen() {
        status = 500;
        responseBody = ERROR_BODY;
        ClaudeExtractionModel model = new ClaudeExtractionModel(client(), MODEL, 1024, breaker(2));

        assertThatThrownBy(() -> model.reply("i", "c")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> model.reply("i", "c")).isInstanceOf(RuntimeException.class);
        int hitsBeforeRefusal = hits.get();
        assertThatThrownBy(() -> model.reply("i", "c")).isInstanceOf(ModelUnavailableException.class);

        assertThat(hits.get()).isEqualTo(hitsBeforeRefusal);
    }

    private AnthropicClient client() {
        return AnthropicOkHttpClient.builder()
                .baseUrl(baseUrl)
                .apiKey("test-only-not-a-key")
                .maxRetries(0)
                .timeout(Duration.ofSeconds(5))
                .build();
    }

    private static CircuitBreaker breaker(int threshold) {
        return new CircuitBreaker(threshold, Duration.ofMinutes(5),
                Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));
    }
}
