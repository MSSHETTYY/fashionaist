package ai.fashionaist.shared;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * The single port to the internal Python AI service. The browser never calls that service;
 * Spring owns auth and data and passes it only what each call needs.
 *
 * <p>Every call has a timeout. Callers decide what a failure means: image analysis marks the
 * job FAILED, the assistant answers 503, the embedding indexer retries on its next run.
 */
@Component
public class AiClient {

    private static final Logger LOG = LoggerFactory.getLogger(AiClient.class);

    private final RestClient fast;
    private final RestClient slow;

    public AiClient(@Value("${fashionaist.ai.base-url}") String baseUrl,
                    @Value("${fashionaist.ai.timeout-seconds:20}") long timeoutSeconds,
                    @Value("${fashionaist.ai.answer-timeout-seconds:90}") long answerTimeoutSeconds) {
        this.fast = client(baseUrl, Duration.ofSeconds(timeoutSeconds));
        this.slow = client(baseUrl, Duration.ofSeconds(answerTimeoutSeconds));
    }

    private static RestClient client(String baseUrl, Duration readTimeout) {
        // HTTP/1.1 explicitly: the JDK client otherwise sends an "Upgrade: h2c" request, which uvicorn
        // rejects, and the request body is lost (the AI service then sees an empty body: 422).
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    /** Embeds texts. {@code kind} is "query" for a search query, "passage" for indexed content. */
    public Embeddings embed(List<String> texts, String kind) {
        return call("embeddings", () -> fast.post().uri("/v1/embeddings")
                .body(Map.of("texts", texts, "kind", kind))
                .retrieve().body(Embeddings.class));
    }

    public float[] embedQuery(String text) {
        return embed(List.of(text), "query").vectors().getFirst();
    }

    /** A query vector plus the active model's calibrated relevance cut-off. */
    public record Query(float[] vector, double minRelevance) {
    }

    public Query query(String text) {
        Embeddings e = embed(List.of(text), "query");
        return new Query(e.vectors().getFirst(), e.minRelevance() == null ? 0.15 : e.minRelevance());
    }

    public ParsedSearch parseSearch(String query) {
        return call("search parse", () -> fast.post().uri("/v1/search/parse")
                .body(Map.of("query", query))
                .retrieve().body(ParsedSearch.class));
    }

    public Map<String, Object> analyseImage(String imageUrl, String sha256) {
        return call("vision", () -> fast.post().uri("/v1/vision/analyse")
                .body(Map.of("image_url", imageUrl, "image_sha256", sha256))
                .retrieve().body(MAP));
    }

    public DesignEdit designEdit(String prompt, Object spec, List<String> tags) {
        return call("design edit", () -> fast.post().uri("/v1/design/edit")
                .body(Map.of("prompt", prompt, "spec", spec, "tags", tags == null ? List.of() : tags))
                .retrieve().body(DesignEdit.class));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DesignEdit(List<Map<String, Object>> patches, List<String> changes, List<AccessoryRequest> accessories,
                             List<String> tags, List<String> unknown) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AccessoryRequest(String category, String colour, String path, String word) {
    }

    public Answer answer(String question, List<Passage> passages, List<Turn> history) {
        return call("assistant", () -> slow.post().uri("/v1/assistant/answer")
                .body(Map.of("question", question, "passages", passages, "history", history))
                .retrieve().body(Answer.class));
    }

    private static <T> T call(String what, java.util.function.Supplier<T> request) {
        try {
            T result = request.get();
            if (result == null) {
                throw new AiUnavailableException("AI service returned an empty " + what + " response");
            }
            return result;
        } catch (RestClientException e) {
            LOG.warn("AI service {} call failed: {}", what, e.getMessage());
            throw new AiUnavailableException("AI service " + what + " call failed", e);
        }
    }

    private static final org.springframework.core.ParameterizedTypeReference<Map<String, Object>> MAP =
            new org.springframework.core.ParameterizedTypeReference<>() {
            };

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Embeddings(String model, int dim, boolean simulated,
                             @com.fasterxml.jackson.annotation.JsonProperty("min_relevance") Double minRelevance,
                             List<float[]> vectors) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ParsedSearch(Map<String, Object> filters, String provider, boolean simulated) {
    }

    /** A retrieved piece of context. {@code id} is the citation number the model must use. */
    public record Passage(int id, String title, String text) {
    }

    public record Turn(String role, String content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Answer(String answer, List<Integer> citations, String provider, boolean simulated,
                         boolean fallback) {
    }

    public static class AiUnavailableException extends RuntimeException {
        public AiUnavailableException(String message) {
            super(message);
        }

        public AiUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
