package ai.fashionaist.stylist;

import ai.fashionaist.catalogue.Product;
import ai.fashionaist.catalogue.ProductRepository;
import ai.fashionaist.design.DesignSpec;
import ai.fashionaist.design.DesignSpec.*;
import ai.fashionaist.design.DesignText;
import ai.fashionaist.design.PriceEstimator;
import ai.fashionaist.design.PricingProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StylistServiceTest {

    private final ProductRepository products = mock(ProductRepository.class);
    private final PriceEstimator prices = new PriceEstimator(new PricingProperties(
            Map.of(Garment.GOWN, bd(4500), Garment.LEHENGA, bd(7500)),
            Map.of(Fabric.COTTON, bd(0.8), Fabric.CHIFFON, bd(1.0), Fabric.SATIN, bd(1.2), Fabric.SILK, bd(1.6), Fabric.VELVET, bd(1.5)),
            Map.of(EmbellishmentType.FLORAL_EMBROIDERY, bd(1200), EmbellishmentType.SEQUINS, bd(900), EmbellishmentType.ZARI_BORDER, bd(1500))));
    private final StylistService stylist = new StylistService(products, prices);

    StylistServiceTest() {
        when(products.search(any(), anyInt(), anyInt())).thenAnswer(inv -> {
            ProductRepository.Filters f = inv.getArgument(0);
            return new ProductRepository.Page(switch (f.category()) {
                case "SHOES" -> List.of(product("SHOES", "Silver heels", "silver", "#C0C0C0"));
                case "BAG" -> List.of(product("BAG", "Pearl clutch", "ivory", "#FFFFF0"));
                case "JEWELLERY" -> List.of(product("JEWELLERY", "Crystal drops", "silver", "#C0C0C0"));
                default -> List.of(product("DUPATTA", "Organza dupatta", "champagne", "#F7E7CE"));
            }, 1, 0, 60);
        });
    }

    @Test
    void mermaidAtKneeLengthIsTheTopSuggestion() {
        DesignSpec spec = spec(Garment.GOWN, Silhouette.MERMAID, Length.KNEE, Fabric.SATIN, "#1F2A44", "#C0C0C0", List.of(), fullStyling());
        var review = stylist.review(spec, List.of(), null);
        assertThat(review.suggestions().getFirst().id()).isEqualTo("proportion-length");
        assertThat(review.suggestions().getFirst().patch()).containsExactly(new StylistService.Patch("length", "FLOOR"));
    }

    @Test
    void overBudgetSuggestsCheaperFabricWithHighestPriority() {
        DesignSpec spec = spec(Garment.GOWN, Silhouette.A_LINE, Length.FLOOR, Fabric.SILK, "#9B111E", "#D4AF37", List.of(), fullStyling());
        var review = stylist.review(spec, List.of(), bd(5000));
        assertThat(review.estimatedPrice()).isEqualByComparingTo("7200");
        assertThat(review.suggestions().getFirst().id()).isEqualTo("budget-fabric");
        assertThat(review.suggestions().getFirst().patch().getFirst().value()).isEqualTo("SATIN");
    }

    @Test
    void clashingAccentIsFlaggedWithAHarmoniousAlternative() {
        DesignSpec spec = spec(Garment.GOWN, Silhouette.A_LINE, Length.FLOOR, Fabric.SATIN, "#E0218A", "#EAA221", List.of(), fullStyling());
        var review = stylist.review(spec, List.of(), null);
        assertThat(review.suggestions()).extracting(StylistService.Suggestion::id).contains("colour-harmony");
    }

    @Test
    void missingAccessoriesArePickedFromTheCatalogue() {
        DesignSpec spec = spec(Garment.LEHENGA, Silhouette.A_LINE, Length.FLOOR, Fabric.SILK, "#2E8B57", "#D4AF37",
                List.of(new Embellishment(EmbellishmentType.ZARI_BORDER, Zone.HEM)), null);
        var review = stylist.review(spec, List.of("WEDDING"), null);
        assertThat(review.suggestions()).extracting(StylistService.Suggestion::category).contains("STYLING");
        assertThat(review.suggestions()).hasSizeLessThanOrEqualTo(5);
    }

    @Test
    void balancedLookHasNoSuggestions() {
        DesignSpec spec = spec(Garment.GOWN, Silhouette.A_LINE, Length.FLOOR, Fabric.SATIN, "#F4C2C2", "#C0C0C0", List.of(), fullStyling());
        var review = stylist.review(spec, List.of(), null);
        assertThat(review.suggestions()).isEmpty();
        assertThat(review.summary()).contains("balanced");
    }

    @Test
    void designTextReadsNaturally() {
        DesignSpec spec = spec(Garment.GOWN, Silhouette.A_LINE, Length.FLOOR, Fabric.SATIN, "#F4C2C2", "#C0C0C0",
                List.of(new Embellishment(EmbellishmentType.FLORAL_EMBROIDERY, Zone.BODICE)), null);
        assertThat(DesignText.describe(spec)).isEqualTo(
                "A floor-length blush pink satin a-line gown with a sweetheart neckline, cap sleeves and a natural waist, "
                        + "accented in silver, with floral embroidery on the bodice.");
    }

    private static Styling fullStyling() {
        return new Styling("s", "b", List.of("j"), "o");
    }

    private static DesignSpec spec(Garment g, Silhouette s, Length l, Fabric f, String primary, String accent,
                                   List<Embellishment> emb, Styling styling) {
        return new DesignSpec(1, g, s, Neckline.SWEETHEART, Sleeves.CAP, l, Waistline.NATURAL, f, new Palette(primary, accent),
                emb, styling, new Source(SourceKind.BLANK, null, null));
    }

    private static Product product(String category, String name, String colour, String hex) {
        return new Product(UUID.randomUUID(), UUID.randomUUID(), "Aurora Couture", "SKU", name, name, category, null, null, null,
                colour, hex, "WEDDING", bd(1500), true, null);
    }

    private static BigDecimal bd(double v) {
        return BigDecimal.valueOf(v);
    }
}
