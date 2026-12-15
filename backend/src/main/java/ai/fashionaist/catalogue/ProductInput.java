package ai.fashionaist.catalogue;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/** Retailer catalogue write model. */
public record ProductInput(
        @NotBlank @Size(max = 64) String sku,
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 2000) String description,
        @NotBlank @Pattern(regexp = "GOWN|LEHENGA|SHOES|BAG|JEWELLERY|DUPATTA|OUTERWEAR") String category,
        @Pattern(regexp = "GOWN|LEHENGA") String garment,
        @Pattern(regexp = "A_LINE|BALL_GOWN|MERMAID|SHEATH|EMPIRE") String silhouette,
        @Pattern(regexp = "COTTON|CHIFFON|SATIN|SILK|VELVET") String fabric,
        @NotBlank @Size(max = 64) String colourName,
        @NotBlank @Pattern(regexp = "^#[0-9A-Fa-f]{6}$") String colourHex,
        @NotBlank @Pattern(regexp = "WEDDING|FESTIVE|COCKTAIL|CASUAL|PARTY") String occasion,
        @NotNull @DecimalMin("1") @DecimalMax("1000000") BigDecimal priceInr,
        // A bundled catalogue image (/catalogue/...) or an https URL; never javascript: or data: URLs.
        @Size(max = 300) @Pattern(regexp = "^(/catalogue/[a-z0-9-]+\\.(jpg|png|webp)|https://\\S+)$") String imageUrl
) {
}
