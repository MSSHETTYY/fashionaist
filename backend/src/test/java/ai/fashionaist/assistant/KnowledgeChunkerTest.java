package ai.fashionaist.assistant;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgeChunkerTest {

    @Test
    void oneChunkPerSectionWithTitleInHeading() {
        String md = """
                # Fabric guide

                ## Silk

                Silk is lustrous.

                ## Velvet

                Velvet is plush.
                """;
        List<KnowledgeChunker.Chunk> chunks = KnowledgeChunker.chunk("fabrics.md", md);
        assertThat(chunks).extracting(KnowledgeChunker.Chunk::heading)
                .containsExactly("Fabric guide › Silk", "Fabric guide › Velvet");
        assertThat(chunks.getFirst().content()).isEqualTo("Silk is lustrous.");
        assertThat(chunks.getFirst().embeddingText()).startsWith("Fabric guide › Silk\n");
    }

    @Test
    void longSectionsSplitOnParagraphs() {
        String para = "word ".repeat(120).trim();
        String md = "# T\n\n## Long\n\n" + para + "\n\n" + para + "\n\n" + para + "\n";
        List<KnowledgeChunker.Chunk> chunks = KnowledgeChunker.chunk("t.md", md);
        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(c -> assertThat(c.content().length()).isLessThanOrEqualTo(KnowledgeChunker.MAX_CHARS + para.length()));
    }

    @Test
    void hashIsStableAndContentSensitive() {
        var a = KnowledgeChunker.chunk("x.md", "# T\n## S\nHello");
        var b = KnowledgeChunker.chunk("x.md", "# T\n## S\nHello");
        var c = KnowledgeChunker.chunk("x.md", "# T\n## S\nHello!");
        assertThat(a.getFirst().sha()).isEqualTo(b.getFirst().sha()).isNotEqualTo(c.getFirst().sha());
    }

    @Test
    void bundledKnowledgeBaseLoadsAndHasNoEmptyChunks() {
        List<KnowledgeChunker.Chunk> chunks = EmbeddingIndexer.loadChunks();
        assertThat(chunks).hasSizeGreaterThan(30);
        assertThat(chunks).allSatisfy(c -> assertThat(c.content()).isNotBlank());
        assertThat(chunks).extracting(KnowledgeChunker.Chunk::sha).doesNotHaveDuplicates();
    }
}
