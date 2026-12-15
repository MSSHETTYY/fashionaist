package ai.fashionaist;

import ai.fashionaist.shared.AiClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The demo journey's guarantees against a real Postgres + pgvector (Testcontainers; skipped without Docker).
 * The AI service is replaced by a deterministic stub.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"fashionaist.indexer.initial-delay-ms=600000"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class JourneyIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    ai.fashionaist.assistant.EmbeddingIndexer indexer;
    @MockitoBean
    AiClient ai;

    private static final String SPEC = """
            {"schemaVersion":1,"garment":"GOWN","silhouette":"A_LINE","neckline":"SWEETHEART","sleeves":"CAP",
             "length":"FLOOR","waistline":"NATURAL","fabric":"COTTON","palette":{"primary":"#F4C2C2","accent":"#D8A7B1"},
             "embellishments":[],"source":{"kind":"BLANK"}}""";

    @BeforeEach
    void stubAi() {
        when(ai.embed(anyList(), anyString())).thenAnswer(inv -> {
            List<String> texts = inv.getArgument(0);
            return new AiClient.Embeddings("stub", 384, true, 0.0, texts.stream().map(JourneyIntegrationTest::vector).toList());
        });
        when(ai.embedQuery(anyString())).thenAnswer(inv -> vector(inv.getArgument(0)));
        when(ai.query(anyString())).thenAnswer(inv -> new AiClient.Query(vector(inv.getArgument(0)), 0.0));
        when(ai.answer(anyString(), anyList(), anyList())).thenAnswer(inv -> {
            List<AiClient.Passage> passages = inv.getArgument(1);
            return new AiClient.Answer("Grounded answer [1].", List.of(passages.getFirst().id()), "stub", true, false);
        });
    }

    @Test
    void retailerCannotSeeAnotherTenantsProduct() throws Exception {
        String aurora = login("retailer@aurora.demo");
        String saffron = login("retailer@saffron.demo");
        JsonNode products = body(mvc.perform(get("/api/v1/retailer/products").header("Authorization", aurora)).andReturn());
        String auroraProduct = products.get(0).get("id").asText();
        mvc.perform(get("/api/v1/retailer/products/" + auroraProduct).header("Authorization", saffron))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/retailer/products").header("Authorization", login("customer@fashionaist.demo")))
                .andExpect(status().isForbidden());
    }

    @Test
    void challengeXpIsAwardedOnceAndVerifiedByTheServer() throws Exception {
        String customer = login("customer@fashionaist.demo");
        String designId = body(mvc.perform(post("/api/v1/designs").header("Authorization", customer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Blush\",\"spec\":" + SPEC + "}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();

        String complete = "{\"designId\":\"" + designId + "\"}";
        JsonNode first = body(mvc.perform(post("/api/v1/gamification/challenges/monochrome-look/complete")
                .header("Authorization", customer).contentType(MediaType.APPLICATION_JSON).content(complete)).andReturn());
        JsonNode second = body(mvc.perform(post("/api/v1/gamification/challenges/monochrome-look/complete")
                .header("Authorization", customer).contentType(MediaType.APPLICATION_JSON).content(complete)).andReturn());
        assertThat(first.get("completed").asBoolean()).isTrue();
        assertThat(second.get("alreadyClaimed").asBoolean()).isTrue();
        assertThat(second.get("xpAwarded").asInt()).isZero();

        JsonNode fail = body(mvc.perform(post("/api/v1/gamification/challenges/wedding-guest/complete")
                .header("Authorization", customer).contentType(MediaType.APPLICATION_JSON).content(complete)).andReturn());
        assertThat(fail.get("completed").asBoolean()).isFalse();
    }

    @Test
    void orderSubmitIsIdempotentAndTransitionsAreEnforced() throws Exception {
        String customer = login("customer@fashionaist.demo");
        String retailer = login("retailer@aurora.demo");
        String designId = body(mvc.perform(post("/api/v1/designs").header("Authorization", customer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"spec\":" + SPEC + "}")).andReturn()).get("id").asText();
        String tenantId = body(mvc.perform(get("/api/v1/retailers").header("Authorization", customer)).andReturn())
                .valueStream().filter(t -> t.get("slug").asText().equals("aurora-couture")).findFirst().orElseThrow().get("id").asText();
        String order = "{\"designId\":\"" + designId + "\",\"tenantId\":\"" + tenantId + "\"}";
        String key = UUID.randomUUID().toString();

        String id1 = body(mvc.perform(post("/api/v1/orders").header("Authorization", customer).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(order)).andExpect(status().isCreated()).andReturn()).get("id").asText();
        String id2 = body(mvc.perform(post("/api/v1/orders").header("Authorization", customer).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(order)).andReturn()).get("id").asText();
        assertThat(id2).isEqualTo(id1);

        mvc.perform(patch("/api/v1/orders/" + id1 + "/status").header("Authorization", retailer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACCEPTED\"}")).andExpect(status().isConflict());
        mvc.perform(patch("/api/v1/orders/" + id1 + "/status").header("Authorization", retailer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"UNDER_REVIEW\"}")).andExpect(status().isOk());
        mvc.perform(patch("/api/v1/orders/" + id1 + "/status").header("Authorization", login("retailer@saffron.demo"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACCEPTED\"}")).andExpect(status().isNotFound());
    }

    @Test
    void optimisticLockRejectsStaleWrites() throws Exception {
        String customer = login("customer@fashionaist.demo");
        String id = body(mvc.perform(post("/api/v1/designs").header("Authorization", customer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"spec\":" + SPEC + "}")).andReturn()).get("id").asText();
        String update = "{\"name\":\"v2\",\"spec\":" + SPEC + "}";
        mvc.perform(put("/api/v1/designs/" + id).header("Authorization", customer).header("If-Match", "\"1\"")
                .contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isOk());
        mvc.perform(put("/api/v1/designs/" + id).header("Authorization", customer).header("If-Match", "\"1\"")
                .contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isPreconditionFailed());
    }

    @Test
    void assistantRetrievesFromTheIndexedKnowledgeBase() throws Exception {
        indexer.run();
        String customer = login("customer@fashionaist.demo");
        JsonNode reply = body(mvc.perform(post("/api/v1/assistant/ask").header("Authorization", customer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"What fabric suits a winter wedding?\"}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(reply.get("retrieved").asInt()).isPositive();
        assertThat(reply.get("citations").size()).isPositive();
        assertThat(reply.get("answer").asText()).contains("[1]");
    }

    private String login(String email) throws Exception {
        var res = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", "demo1234")))).andExpect(status().isOk()).andReturn();
        return "Bearer " + body(res).get("accessToken").asText();
    }

    private JsonNode body(org.springframework.test.web.servlet.MvcResult res) throws Exception {
        return json.readTree(res.getResponse().getContentAsString());
    }

    /** Deterministic stand-in embedding: same text, same unit vector. */
    static float[] vector(String text) {
        float[] v = new float[384];
        java.util.Random r = new java.util.Random(text.hashCode());
        double norm = 0;
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) r.nextGaussian();
            norm += v[i] * v[i];
        }
        for (int i = 0; i < v.length; i++) {
            v[i] /= (float) Math.sqrt(norm);
        }
        // Bias every vector the same way so similarities are positive and retrieval returns results.
        v[0] = Math.abs(v[0]) + 0.9f;
        return v;
    }
}
