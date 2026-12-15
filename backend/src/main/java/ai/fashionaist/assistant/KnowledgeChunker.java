package ai.fashionaist.assistant;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Splits a Markdown guide into retrieval chunks: one per "## " section, with long sections split
 * further on paragraph boundaries. Each chunk keeps its document title and section heading, because
 * a heading is the best one-line summary a retriever (and a citation) can get.
 */
public final class KnowledgeChunker {

    public static final int MAX_CHARS = 900;

    public record Chunk(String source, String heading, String content, String sha) {

        /** What is embedded: heading plus body, so a query matching the heading finds the chunk. */
        public String embeddingText() {
            return heading + "\n" + content;
        }
    }

    private KnowledgeChunker() {
    }

    public static List<Chunk> chunk(String source, String markdown) {
        String title = source;
        List<Chunk> out = new ArrayList<>();
        String section = null;
        StringBuilder body = new StringBuilder();
        for (String line : markdown.replace("\r\n", "\n").split("\n")) {
            if (line.startsWith("# ")) {
                title = line.substring(2).trim();
            } else if (line.startsWith("## ")) {
                flush(out, source, title, section, body);
                section = line.substring(3).trim();
                body.setLength(0);
            } else {
                body.append(line).append('\n');
            }
        }
        flush(out, source, title, section, body);
        return out;
    }

    private static void flush(List<Chunk> out, String source, String title, String section, StringBuilder body) {
        String text = body.toString().trim();
        if (text.isEmpty()) {
            return;
        }
        String heading = section == null ? title : title + " › " + section;
        StringBuilder piece = new StringBuilder();
        for (String paragraph : text.split("\n\\s*\n")) {
            if (piece.length() > 0 && piece.length() + paragraph.length() > MAX_CHARS) {
                out.add(make(source, heading, piece.toString().trim()));
                piece.setLength(0);
            }
            piece.append(paragraph.trim()).append("\n\n");
        }
        if (piece.length() > 0) {
            out.add(make(source, heading, piece.toString().trim()));
        }
    }

    private static Chunk make(String source, String heading, String content) {
        return new Chunk(source, heading, content, sha256(source + "\u0000" + heading + "\u0000" + content));
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
