package ai.fashionaist.assistant;

import ai.fashionaist.catalogue.Product;
import ai.fashionaist.catalogue.ProductRepository;
import ai.fashionaist.shared.AiClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Keeps the vector index current: embeds the knowledge base (resources/knowledge/*.md) and every
 * product whose embedding is missing or was produced by a different model.
 *
 * <p>Runs on a schedule rather than at startup, so the app boots and serves the catalogue even when
 * the AI service is down; the index fills in as soon as the service is reachable. Re-runs are cheap:
 * unchanged chunks are skipped by content hash.
 */
@Component
public class EmbeddingIndexer {

    private static final Logger LOG = LoggerFactory.getLogger(EmbeddingIndexer.class);
    private static final int BATCH = 32;

    private final AiClient ai;
    private final KnowledgeRepository knowledge;
    private final ProductRepository products;

    public EmbeddingIndexer(AiClient ai, KnowledgeRepository knowledge, ProductRepository products) {
        this.ai = ai;
        this.knowledge = knowledge;
        this.products = products;
    }

    @Scheduled(initialDelayString = "${fashionaist.indexer.initial-delay-ms:5000}",
            fixedDelayString = "${fashionaist.indexer.interval-ms:60000}")
    public void run() {
        try {
            String model = ai.embed(List.of("ping"), "passage").model();
            int chunks = syncKnowledge(model);
            int embedded = embedProducts(model);
            if (chunks > 0 || embedded > 0) {
                LOG.info("Embedding index updated with model {}: {} knowledge chunks, {} products", model, chunks, embedded);
            }
        } catch (AiClient.AiUnavailableException e) {
            LOG.debug("Embedding index not updated, AI service unavailable: {}", e.getMessage());
        }
    }

    int syncKnowledge(String model) {
        List<KnowledgeChunker.Chunk> chunks = loadChunks();
        Set<String> current = chunks.stream().map(KnowledgeChunker.Chunk::sha).collect(Collectors.toSet());
        knowledge.deleteStale(current, model);
        Set<String> done = knowledge.shasForModel(model);
        List<KnowledgeChunker.Chunk> todo = chunks.stream().filter(c -> !done.contains(c.sha())).toList();
        for (int i = 0; i < todo.size(); i += BATCH) {
            List<KnowledgeChunker.Chunk> batch = todo.subList(i, Math.min(todo.size(), i + BATCH));
            AiClient.Embeddings e = ai.embed(batch.stream().map(KnowledgeChunker.Chunk::embeddingText).toList(), "passage");
            for (int j = 0; j < batch.size(); j++) {
                knowledge.insert(batch.get(j), e.vectors().get(j), e.model());
            }
        }
        return todo.size();
    }

    int embedProducts(String model) {
        // The stored tag is model + product-text version, so changing either re-embeds every product.
        String tag = model + "#" + Product.TEXT_VERSION;
        int total = 0;
        List<Product> batch;
        while (!(batch = products.needingEmbedding(tag, BATCH)).isEmpty()) {
            AiClient.Embeddings e = ai.embed(batch.stream().map(Product::asText).toList(), "passage");
            for (int j = 0; j < batch.size(); j++) {
                products.saveEmbedding(batch.get(j).id(), e.vectors().get(j), e.model() + "#" + Product.TEXT_VERSION);
            }
            total += batch.size();
            if (!e.model().equals(model)) {
                break; // the service switched model mid-run; the next run starts over consistently
            }
        }
        return total;
    }

    static List<KnowledgeChunker.Chunk> loadChunks() {
        try {
            Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath*:knowledge/*.md");
            List<KnowledgeChunker.Chunk> out = new ArrayList<>();
            for (Resource file : files) {
                String text = file.getContentAsString(StandardCharsets.UTF_8);
                out.addAll(KnowledgeChunker.chunk(file.getFilename(), text));
            }
            return out;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read knowledge base", e);
        }
    }
}
