package ai.fashionaist.assistant;

import ai.fashionaist.analytics.AnalyticsService;
import ai.fashionaist.catalogue.Product;
import ai.fashionaist.catalogue.ProductRepository;
import ai.fashionaist.design.Design;
import ai.fashionaist.design.DesignService;
import ai.fashionaist.design.DesignText;
import ai.fashionaist.shared.AiClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Retrieval-augmented answers about style, fabrics, occasions, the platform and the catalogue.
 *
 * <ol>
 *   <li>Embed the question (same model as the index).</li>
 *   <li>Retrieve the nearest knowledge chunks and catalogue products from pgvector, dropping weak matches.</li>
 *   <li>Optionally add the customer's own design as context ("does my design suit a sangeet?").</li>
 *   <li>Ask the AI service to answer only from those numbered passages and cite them.</li>
 * </ol>
 * Spring keeps ownership of data: the AI service only ever sees the passages chosen here.
 */
@Service
public class AssistantService {

    public enum SourceKind { KNOWLEDGE, PRODUCT, DESIGN }

    public record Citation(int id, SourceKind kind, String title, String source, UUID productId, String snippet,
                           double similarity) {
    }

    public record Reply(String answer, List<Citation> citations, String provider, boolean simulated, boolean fallback,
                        int retrieved) {
    }

    private final AiClient ai;
    private final KnowledgeRepository knowledge;
    private final ProductRepository products;
    private final DesignService designs;
    private final AnalyticsService analytics;
    private final int knowledgeK;
    private final int productK;
    private final double minSimilarity;

    public AssistantService(AiClient ai, KnowledgeRepository knowledge, ProductRepository products, DesignService designs,
                            AnalyticsService analytics,
                            @Value("${fashionaist.rag.knowledge-k:5}") int knowledgeK,
                            @Value("${fashionaist.rag.product-k:4}") int productK,
                            @Value("${fashionaist.rag.min-similarity:-1}") double minSimilarity) {
        this.ai = ai;
        this.knowledge = knowledge;
        this.products = products;
        this.designs = designs;
        this.analytics = analytics;
        this.knowledgeK = knowledgeK;
        this.productK = productK;
        this.minSimilarity = minSimilarity;
    }

    public Reply ask(UUID user, String question, UUID designId, List<AiClient.Turn> history) {
        AiClient.Query query = ai.query(question);
        float[] q = query.vector();
        // Each embedding model has its own similarity scale; the AI service reports a calibrated cut-off.
        // A configured value (>= 0) overrides it.
        double minSimilarity = this.minSimilarity >= 0 ? this.minSimilarity : query.minRelevance();

        List<AiClient.Passage> passages = new ArrayList<>();
        List<Citation> citations = new ArrayList<>();
        int n = 1;

        if (designId != null) {
            Design d = designs.get(user, designId);
            String text = "The customer's current design \"" + d.name() + "\": " + DesignText.describe(d.spec())
                    + " Estimated price ₹" + d.estimatedPrice().toPlainString() + "."
                    + (d.tags().isEmpty() ? "" : " Tagged " + String.join(", ", d.tags()).toLowerCase() + ".");
            passages.add(new AiClient.Passage(n, "Your design: " + d.name(), text));
            citations.add(new Citation(n++, SourceKind.DESIGN, d.name(), "your design", null, text, 1.0));
        }
        for (KnowledgeRepository.Hit h : knowledge.nearest(q, knowledgeK)) {
            if (h.similarity() < minSimilarity) {
                continue;
            }
            passages.add(new AiClient.Passage(n, h.heading(), h.content()));
            citations.add(new Citation(n++, SourceKind.KNOWLEDGE, h.heading(), h.source(), null, snippet(h.content()), h.similarity()));
        }
        for (Product.Scored s : products.nearest(q, null, productK)) {
            if (s.similarity() < minSimilarity) {
                continue;
            }
            Product p = s.product();
            passages.add(new AiClient.Passage(n, "Catalogue: " + p.name(), p.asText() + " Sold by " + p.tenantName() + "."));
            citations.add(new Citation(n++, SourceKind.PRODUCT, p.name(), p.tenantName(), p.id(), snippet(p.asText()), s.similarity()));
        }

        analytics.record("ASSISTANT_QUESTION", user, null, Map.of("question", question, "retrieved", passages.size()));
        if (passages.isEmpty()) {
            return new Reply("I couldn't find anything in the FashionAIst style guides or catalogue about that. "
                    + "Try asking about colours, fabrics, silhouettes, occasions, styling, orders or challenges.",
                    List.of(), "none", false, false, 0);
        }

        AiClient.Answer a = ai.answer(question, passages, trim(history));
        Set<Integer> used = new HashSet<>(a.citations() == null ? List.of() : a.citations());
        List<Citation> cited = citations.stream().filter(c -> used.contains(c.id())).toList();
        // Only what the answer actually cites: listing every retrieved passage would make an uncited answer look sourced.
        return new Reply(a.answer(), cited, a.provider(), a.simulated(), a.fallback(), passages.size());
    }

    /** Last few turns only, each capped: keeps prompts small on a CPU model. */
    private static List<AiClient.Turn> trim(List<AiClient.Turn> history) {
        if (history == null) {
            return List.of();
        }
        return history.stream()
                .filter(t -> t != null && t.content() != null && ("user".equals(t.role()) || "assistant".equals(t.role())))
                .skip(Math.max(0, history.size() - 6))
                .map(t -> new AiClient.Turn(t.role(), t.content().length() > 600 ? t.content().substring(0, 600) : t.content()))
                .toList();
    }

    private static String snippet(String s) {
        return s.length() > 220 ? s.substring(0, 217) + "..." : s;
    }
}
