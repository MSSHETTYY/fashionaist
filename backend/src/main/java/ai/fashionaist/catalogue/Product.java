package ai.fashionaist.catalogue;

import java.math.BigDecimal;
import java.util.UUID;

public record Product(
        UUID id,
        UUID tenantId,
        String tenantName,
        String sku,
        String name,
        String description,
        String category,
        String garment,
        String silhouette,
        String fabric,
        String colourName,
        String colourHex,
        String occasion,
        BigDecimal priceInr,
        boolean active,
        String imageUrl
) {

    public static final java.util.Set<String> CATEGORIES =
            java.util.Set.of("GOWN", "LEHENGA", "SHOES", "BAG", "JEWELLERY", "DUPATTA", "OUTERWEAR");
    public static final java.util.Set<String> OCCASIONS =
            java.util.Set.of("WEDDING", "FESTIVE", "COCKTAIL", "CASUAL", "PARTY");

    /** Bump when {@link #asText()} changes: stored embeddings tagged with an older version are re-embedded. */
    public static final String TEXT_VERSION = "t2";

    /** The text that is embedded for semantic search and quoted to the assistant as context. */
    public String asText() {
        StringBuilder sb = new StringBuilder(name).append(". ");
        String family = ai.fashionaist.shared.Colours.family(colourName);
        sb.append(colourName).append(family.isEmpty() ? "" : " (" + family + ")").append(' ');
        if (fabric != null) {
            sb.append(fabric.toLowerCase()).append(' ');
        }
        if (silhouette != null) {
            sb.append(silhouette.toLowerCase().replace('_', '-')).append(' ');
        }
        sb.append(category.toLowerCase()).append(" for ").append(occasion.toLowerCase()).append(" occasions. ");
        sb.append(description).append(" Price ₹").append(priceInr.toPlainString()).append('.');
        return sb.toString();
    }

    /** Scored search hit: similarity is cosine similarity in [−1, 1], higher is closer. */
    public record Scored(Product product, double similarity) {
    }
}
