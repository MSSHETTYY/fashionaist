package ai.fashionaist.design;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;

/**
 * The canonical design document. The renderer draws it, the price estimator prices it,
 * the stylist critiques it, the challenge engine verifies it and orders turn it into a
 * production spec. Mirrors contracts/design-spec.schema.json; keep the two in sync.
 */
public record DesignSpec(
        @NotNull @Min(1) @Max(1) Integer schemaVersion,
        @NotNull Garment garment,
        @NotNull Silhouette silhouette,
        @NotNull Neckline neckline,
        @NotNull Sleeves sleeves,
        @NotNull Length length,
        @NotNull Waistline waistline,
        @NotNull Fabric fabric,
        @NotNull @Valid Palette palette,
        @NotNull @Size(max = 3) List<@Valid Embellishment> embellishments,
        @Valid Styling styling,
        @Valid Source source
) {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public enum Garment { GOWN, LEHENGA }
    public enum Silhouette { A_LINE, BALL_GOWN, MERMAID, SHEATH, EMPIRE }
    public enum Neckline { SWEETHEART, V_NECK, ROUND, BOAT, HALTER, OFF_SHOULDER }
    public enum Sleeves { SLEEVELESS, CAP, SHORT, THREE_QUARTER, FULL }
    public enum Length { KNEE, MIDI, ANKLE, FLOOR }
    public enum Waistline { NATURAL, EMPIRE, DROPPED }
    public enum Fabric { COTTON, CHIFFON, SATIN, SILK, VELVET }
    public enum EmbellishmentType { FLORAL_EMBROIDERY, SEQUINS, ZARI_BORDER }
    public enum Zone { BODICE, SKIRT, HEM, SLEEVES, DUPATTA }
    public enum SourceKind { BLANK, INSPIRATION, REMIX }

    private static final String HEX = "^#[0-9A-Fa-f]{6}$";

    public record Palette(@NotNull @Pattern(regexp = HEX) String primary,
                          @Pattern(regexp = HEX) String accent) {
    }

    public record Embellishment(@NotNull EmbellishmentType type, @NotNull Zone zone) {
    }

    public record Styling(String shoes, String bag, @Size(max = 5) List<String> jewellery, String outerwear) {
    }

    public record Source(@NotNull SourceKind kind, String analysisJobId, String parentDesignId) {
    }
}
