package yalla.extract;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.TextBlock;
import com.anthropic.models.messages.Usage;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Claude API behind {@link ExtractionModel} (ADR 0024). Each call sends Yalla's instructions as the
 * system prompt, the quoted message as the only user turn, and no tools. The output is constrained to the
 * extraction schema with structured output, and the parser still checks every answer (ADR 0010).
 *
 * <p>The SDK retries transient errors (see the client's {@code maxRetries}). The circuit breaker counts
 * whole calls that fail after those retries, and refuses calls while it is open (ADR 0022).
 */
public final class ClaudeExtractionModel implements ExtractionModel {

    private static final Map<String, Object> SCHEMA = loadSchema();

    private final AnthropicClient client;
    private final String model;
    private final long maxOutputTokens;
    private final CircuitBreaker breaker;

    public ClaudeExtractionModel(AnthropicClient client, String model, long maxOutputTokens, CircuitBreaker breaker) {
        this.client = client;
        this.model = model;
        this.maxOutputTokens = maxOutputTokens;
        this.breaker = breaker;
    }

    @Override
    public String extract(String instructions, String content) {
        return reply(instructions, content).text();
    }

    @Override
    public ModelReply reply(String instructions, String content) {
        if (!breaker.allowsCall()) {
            throw new ModelUnavailableException("model calls are paused after repeated failures");
        }
        try {
            Message message = client.messages().create(params(instructions, content));
            breaker.success();
            String text = message.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(TextBlock::text)
                    .collect(Collectors.joining());
            Usage usage = message.usage();
            return new ModelReply(text, Optional.of(usage.inputTokens()), Optional.of(usage.outputTokens()));
        } catch (RuntimeException e) {
            breaker.failure();
            throw e;
        }
    }

    MessageCreateParams params(String instructions, String content) {
        Map<String, JsonValue> schema = new LinkedHashMap<>();
        SCHEMA.forEach((key, value) -> schema.put(key, JsonValue.from(value)));
        return MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxOutputTokens)
                .system(instructions)
                .addUserMessage(content)
                .outputConfig(OutputConfig.builder()
                        .format(JsonOutputFormat.builder()
                                .type(JsonValue.from("json_schema"))
                                .schema(JsonOutputFormat.Schema.builder().additionalProperties(schema).build())
                                .build())
                        .build())
                .build();
    }

    private static Map<String, Object> loadSchema() {
        try (InputStream in = ClaudeExtractionModel.class.getResourceAsStream("/extract/extraction-schema.json")) {
            if (in == null) {
                throw new IllegalStateException("extraction schema is missing from the classpath");
            }
            return JsonMapper.builder().build().readValue(in, new tools.jackson.core.type.TypeReference<>() {
            });
        } catch (IOException e) {
            throw new IllegalStateException("extraction schema could not be read", e);
        }
    }
}
