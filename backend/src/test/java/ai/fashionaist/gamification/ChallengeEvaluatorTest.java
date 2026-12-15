package ai.fashionaist.gamification;

import ai.fashionaist.design.Design;
import ai.fashionaist.design.DesignSpec;
import ai.fashionaist.design.DesignSpec.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ChallengeEvaluatorTest {

    @Test
    void monochromePassesForShadesOfOneHue() {
        Design d = design(Garment.GOWN, Fabric.SATIN, "#F4C2C2", "#D8A7B1", List.of(), null, 6600);
        assertThat(eval(Map.of("type", "MONOCHROME", "maxDeltaE", 10), d).passed()).isTrue();
    }

    @Test
    void monochromeFailsForDifferentHues() {
        Design d = design(Garment.GOWN, Fabric.SATIN, "#F4C2C2", "#2E8B57", List.of(), null, 6600);
        var result = eval(Map.of("type", "MONOCHROME", "maxDeltaE", 10), d);
        assertThat(result.passed()).isFalse();
        assertThat(result.reason()).contains("emerald");
    }

    @Test
    void priceBelowChecksGarmentAndEstimate() {
        Map<String, Object> rule = Map.of("type", "PRICE_BELOW", "garment", "GOWN", "maxPrice", 5000);
        assertThat(eval(rule, design(Garment.GOWN, Fabric.COTTON, "#F4C2C2", null, List.of(), null, 3600)).passed()).isTrue();
        assertThat(eval(rule, design(Garment.GOWN, Fabric.SILK, "#F4C2C2", null, List.of(), null, 7200)).passed()).isFalse();
        assertThat(eval(rule, design(Garment.LEHENGA, Fabric.COTTON, "#F4C2C2", null, List.of(), null, 3000)).passed()).isFalse();
    }

    @Test
    void fullyStyledNeedsTagShoesBagAndJewellery() {
        Map<String, Object> rule = Map.of("type", "FULLY_STYLED", "tag", "WEDDING");
        Styling full = new Styling("s1", "b1", List.of("j1"), null);
        assertThat(eval(rule, design(Garment.GOWN, Fabric.SILK, "#9B111E", null, List.of("WEDDING"), full, 7200)).passed()).isTrue();
        assertThat(eval(rule, design(Garment.GOWN, Fabric.SILK, "#9B111E", null, List.of(), full, 7200)).passed()).isFalse();
        Styling noBag = new Styling("s1", null, List.of("j1"), null);
        assertThat(eval(rule, design(Garment.GOWN, Fabric.SILK, "#9B111E", null, List.of("WEDDING"), noBag, 7200)).passed()).isFalse();
    }

    @Test
    void sameFabricCountsAllUserDesigns() {
        Design a = design(Garment.GOWN, Fabric.VELVET, "#800000", null, List.of(), null, 6750);
        Design b = design(Garment.LEHENGA, Fabric.VELVET, "#800000", null, List.of(), null, 11250);
        Design c = design(Garment.GOWN, Fabric.SILK, "#800000", null, List.of(), null, 7200);
        Map<String, Object> rule = Map.of("type", "SAME_FABRIC_COUNT", "count", 3);
        assertThat(ChallengeEvaluator.evaluate(rule, a, List.of(a, b, c)).passed()).isFalse();
        Design d = design(Garment.GOWN, Fabric.VELVET, "#2E8B57", null, List.of(), null, 6750);
        assertThat(ChallengeEvaluator.evaluate(rule, a, List.of(a, b, c, d)).passed()).isTrue();
    }

    @Test
    void festiveCollectionNeedsTwoGarmentTypes() {
        Map<String, Object> rule = Map.of("type", "TAGGED_COLLECTION", "tag", "FESTIVE", "count", 3, "garmentTypes", 2);
        Design g1 = design(Garment.GOWN, Fabric.SILK, "#EAA221", null, List.of("FESTIVE"), null, 7200);
        Design g2 = design(Garment.GOWN, Fabric.SILK, "#EAA221", null, List.of("FESTIVE"), null, 7200);
        Design g3 = design(Garment.GOWN, Fabric.SILK, "#EAA221", null, List.of("FESTIVE"), null, 7200);
        assertThat(ChallengeEvaluator.evaluate(rule, g1, List.of(g1, g2, g3)).passed()).isFalse();
        Design l = design(Garment.LEHENGA, Fabric.SILK, "#EAA221", null, List.of("FESTIVE"), null, 12000);
        assertThat(ChallengeEvaluator.evaluate(rule, g1, List.of(g1, g2, l)).passed()).isTrue();
    }

    @Test
    void unknownRuleFailsSafely() {
        Design d = design(Garment.GOWN, Fabric.SATIN, "#F4C2C2", null, List.of(), null, 5400);
        assertThat(eval(Map.of("type", "NOPE"), d).passed()).isFalse();
    }

    private static ChallengeEvaluator.Result eval(Map<String, Object> rule, Design d) {
        return ChallengeEvaluator.evaluate(rule, d, List.of(d));
    }

    static Design design(Garment garment, Fabric fabric, String primary, String accent, List<String> tags, Styling styling, int price) {
        DesignSpec spec = new DesignSpec(1, garment, Silhouette.A_LINE, Neckline.SWEETHEART, Sleeves.CAP, Length.FLOOR,
                Waistline.NATURAL, fabric, new Palette(primary, accent), List.of(), styling,
                new Source(SourceKind.BLANK, null, null));
        return new Design(UUID.randomUUID(), UUID.randomUUID(), "Test", null, 1, tags, BigDecimal.valueOf(price), spec,
                Instant.now(), Instant.now());
    }
}
