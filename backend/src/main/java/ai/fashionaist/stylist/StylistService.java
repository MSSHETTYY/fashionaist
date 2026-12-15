package ai.fashionaist.stylist;

import ai.fashionaist.catalogue.Product;
import ai.fashionaist.catalogue.ProductRepository;
import ai.fashionaist.design.DesignSpec;
import ai.fashionaist.design.DesignSpec.*;
import ai.fashionaist.design.PriceEstimator;
import ai.fashionaist.shared.Colours;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;

/**
 * The AI stylist's logic: a deterministic rule engine (colour theory, occasion, proportion, budget,
 * completeness). Every suggestion explains itself and carries a patch the customer can accept.
 * Free, testable, and it never invents a product: styling picks come from the real catalogue.
 */
@Service
public class StylistService {

    /** A change the client applies to the spec if the suggestion is accepted. */
    public record Patch(String path, Object value) {
    }

    public record Suggestion(String id, String category, int priority, String message, String rationale, List<Patch> patch) {
    }

    public record Review(List<Suggestion> suggestions, String summary, BigDecimal estimatedPrice) {
    }

    private final ProductRepository products;
    private final PriceEstimator prices;

    public StylistService(ProductRepository products, PriceEstimator prices) {
        this.products = products;
        this.prices = prices;
    }

    public Review review(DesignSpec spec, List<String> tags, BigDecimal budget) {
        List<Suggestion> out = new ArrayList<>();
        Set<String> t = new HashSet<>(tags == null ? List.of() : tags);
        BigDecimal price = prices.estimateInr(spec);

        colour(spec, out);
        proportion(spec, out);
        occasion(spec, t, out);
        embellishment(spec, out);
        budget(spec, price, budget, out);
        styling(spec, t, out);

        List<Suggestion> top = out.stream()
                .sorted(Comparator.comparingInt(Suggestion::priority).reversed().thenComparing(Suggestion::id))
                .limit(5).toList();
        String summary = top.isEmpty()
                ? "This look is balanced: colours, proportions and styling all work together."
                : top.size() + " suggestion" + (top.size() == 1 ? "" : "s") + " to refine this look.";
        return new Review(top, summary, price);
    }

    private static void colour(DesignSpec s, List<Suggestion> out) {
        String primary = s.palette().primary();
        String accent = s.palette().accent();
        String primaryName = Colours.nearest(primary).name();
        if (accent == null) {
            if (!Colours.isNeutral(primary)) {
                String metallic = Colours.lab(primary)[0] > 60 ? "#C0C0C0" : "#D4AF37";
                out.add(new Suggestion("colour-accent", "COLOUR", 60,
                        "Add a " + (metallic.equals("#C0C0C0") ? "silver" : "gold") + " accent",
                        "A metallic accent frames " + primaryName + " without competing with it; silver suits light shades, gold suits deep ones.",
                        List.of(new Patch("palette.accent", metallic))));
            }
            return;
        }
        if (Colours.isNeutral(accent) || Colours.isNeutral(primary)) {
            return;
        }
        double hueGap = Colours.hueDistance(primary, accent);
        if (hueGap > 45 && hueGap < 150) {
            String analogous = Colours.rotateHue(primary, 30);
            String complement = Colours.rotateHue(primary, 180);
            out.add(new Suggestion("colour-harmony", "COLOUR", 80,
                    "Rethink the accent: " + Colours.nearest(accent).name() + " sits awkwardly with " + primaryName,
                    "The two hues are " + Math.round(hueGap) + "° apart on the colour wheel. Harmonious pairs are close (analogous, under 45°) "
                            + "or opposite (complementary, around 180°). Try " + Colours.nearest(analogous).name()
                            + " for a soft look or " + Colours.nearest(complement).name() + " for contrast.",
                    List.of(new Patch("palette.accent", analogous))));
        }
    }

    private static void proportion(DesignSpec s, List<Suggestion> out) {
        if (s.garment() == Garment.GOWN && (s.silhouette() == Silhouette.MERMAID || s.silhouette() == Silhouette.BALL_GOWN)
                && (s.length() == Length.KNEE || s.length() == Length.MIDI)) {
            out.add(new Suggestion("proportion-length", "PROPORTION", 90,
                    "Take the " + words(s.silhouette()) + " to the floor",
                    "A " + words(s.silhouette()) + " silhouette needs length: the flare or volume reads as unfinished when it stops at the "
                            + words(s.length()) + ".",
                    List.of(new Patch("length", "FLOOR"))));
        }
        if (s.neckline() == Neckline.OFF_SHOULDER && s.sleeves() == Sleeves.FULL) {
            out.add(new Suggestion("proportion-sleeves", "PROPORTION", 70,
                    "Try cap sleeves with the off-shoulder neckline",
                    "Full sleeves under an off-shoulder neckline restrict arm movement and hide the shoulder line the neckline is meant to show.",
                    List.of(new Patch("sleeves", "CAP"))));
        }
        if (s.neckline() == Neckline.HALTER && s.sleeves() != Sleeves.SLEEVELESS) {
            out.add(new Suggestion("proportion-halter", "PROPORTION", 75,
                    "Halter necklines work best sleeveless",
                    "A halter is cut to bare the shoulders and arms; sleeves fight the line of the strap.",
                    List.of(new Patch("sleeves", "SLEEVELESS"))));
        }
        if (s.silhouette() == Silhouette.EMPIRE && s.waistline() != Waistline.EMPIRE) {
            out.add(new Suggestion("proportion-waist", "PROPORTION", 65,
                    "Raise the waistline to match the empire silhouette",
                    "An empire silhouette is defined by a waist just under the bust; a natural or dropped waist blurs it.",
                    List.of(new Patch("waistline", "EMPIRE"))));
        }
    }

    private static void occasion(DesignSpec s, Set<String> tags, List<Suggestion> out) {
        if ((tags.contains("WEDDING") || tags.contains("FESTIVE")) && s.fabric() == Fabric.COTTON) {
            out.add(new Suggestion("occasion-fabric", "OCCASION", 70,
                    "Choose silk for a " + (tags.contains("WEDDING") ? "wedding" : "festive") + " look",
                    "Cotton reads as daywear. Silk has the sheen and drape guests expect at ceremonies, and it holds embroidery well.",
                    List.of(new Patch("fabric", "SILK"))));
        }
        if (tags.contains("SUMMER") && s.fabric() == Fabric.VELVET) {
            out.add(new Suggestion("season-fabric", "OCCASION", 85,
                    "Swap velvet for chiffon in summer",
                    "Velvet traps heat; chiffon is light and breathable and still drapes beautifully.",
                    List.of(new Patch("fabric", "CHIFFON"))));
        }
        if (tags.contains("CASUAL") && s.length() == Length.FLOOR && s.garment() == Garment.GOWN) {
            out.add(new Suggestion("occasion-length", "OCCASION", 50,
                    "Try a midi length for a casual setting",
                    "Floor length signals a formal event; midi keeps the silhouette but is easier to wear by day.",
                    List.of(new Patch("length", "MIDI"))));
        }
    }

    private static void embellishment(DesignSpec s, List<Suggestion> out) {
        Set<EmbellishmentType> types = EnumSet.noneOf(EmbellishmentType.class);
        s.embellishments().forEach(e -> types.add(e.type()));
        if (types.contains(EmbellishmentType.SEQUINS) && types.contains(EmbellishmentType.ZARI_BORDER) && s.embellishments().size() >= 3) {
            List<Embellishment> calmer = s.embellishments().stream().filter(e -> e.type() != EmbellishmentType.SEQUINS).toList();
            out.add(new Suggestion("embellishment-balance", "EMBELLISHMENT", 75,
                    "Let the zari border lead and drop the sequins",
                    "Sequins and zari both catch light; together on three zones they compete. One statement embellishment looks more expensive.",
                    List.of(new Patch("embellishments", calmer))));
        }
        if (s.garment() == Garment.LEHENGA && s.embellishments().isEmpty()) {
            out.add(new Suggestion("embellishment-lehenga", "EMBELLISHMENT", 55,
                    "Add a zari border to the hem",
                    "A plain lehenga skirt can look unfinished; a border at the hem gives weight and movement.",
                    List.of(new Patch("embellishments", List.of(new Embellishment(EmbellishmentType.ZARI_BORDER, Zone.HEM))))));
        }
    }

    private static void budget(DesignSpec s, BigDecimal price, BigDecimal budget, List<Suggestion> out) {
        if (budget == null || price.compareTo(budget) <= 0) {
            return;
        }
        Fabric cheaper = switch (s.fabric()) {
            case SILK, VELVET -> Fabric.SATIN;
            case SATIN -> Fabric.CHIFFON;
            default -> null;
        };
        if (cheaper != null) {
            out.add(new Suggestion("budget-fabric", "BUDGET", 95,
                    "Switch to " + words(cheaper) + " to get closer to your ₹" + budget.toPlainString() + " budget",
                    "The estimate is ₹" + price.toPlainString() + ". Fabric is the biggest multiplier on price; "
                            + words(cheaper) + " keeps the silhouette and costs less.",
                    List.of(new Patch("fabric", cheaper.name()))));
        } else if (!s.embellishments().isEmpty()) {
            out.add(new Suggestion("budget-embellishment", "BUDGET", 90,
                    "Remove an embellishment to fit the budget",
                    "Each embellishment adds a fixed amount to the estimate of ₹" + price.toPlainString() + ".",
                    List.of(new Patch("embellishments", s.embellishments().subList(0, s.embellishments().size() - 1)))));
        }
    }

    private void styling(DesignSpec s, Set<String> tags, List<Suggestion> out) {
        Styling st = s.styling();
        String occasion = tags.stream().filter(Product.OCCASIONS::contains).findFirst().orElse(null);
        if (st == null || st.shoes() == null) {
            pick("SHOES", s, occasion).ifPresent(p -> out.add(stylingSuggestion("styling-shoes", 60, "shoes", p,
                    "Shoes in " + p.colourName() + " " + relation(s, p) + ".", "styling.shoes", p.id().toString())));
        }
        if (st == null || st.bag() == null) {
            pick("BAG", s, occasion).ifPresent(p -> out.add(stylingSuggestion("styling-bag", 45, "bag", p,
                    "A " + p.colourName() + " bag " + relation(s, p) + ".", "styling.bag", p.id().toString())));
        }
        if (st == null || st.jewellery() == null || st.jewellery().isEmpty()) {
            String why = switch (s.neckline()) {
                case SWEETHEART, V_NECK -> "An open neckline like a " + words(s.neckline()) + " is made for a necklace.";
                case HALTER, OFF_SHOULDER, BOAT -> "With a " + words(s.neckline()) + " neckline, earrings draw the eye without crowding the neck.";
                default -> "Jewellery finishes the look and ties the accent colour in.";
            };
            pick("JEWELLERY", s, occasion).ifPresent(p -> out.add(stylingSuggestion("styling-jewellery", 50, "jewellery", p, why,
                    "styling.jewellery", List.of(p.id().toString()))));
        }
        if (s.garment() == Garment.LEHENGA && (st == null || st.outerwear() == null)) {
            pick("DUPATTA", s, occasion).ifPresent(p -> out.add(stylingSuggestion("styling-dupatta", 55, "dupatta", p,
                    "A lehenga is traditionally completed with a dupatta; " + p.colourName() + " " + relation(s, p) + ".",
                    "styling.outerwear", p.id().toString())));
        }
    }

    /** The catalogue product of a category that best harmonises with the design's colours. */
    private Optional<Product> pick(String category, DesignSpec s, String occasion) {
        var filters = new ProductRepository.Filters(category, null, null, null, null, null, null, null, null, null);
        List<Product> candidates = products.search(filters, 0, 60).items();
        String target = s.palette().accent() != null ? s.palette().accent() : s.palette().primary();
        return candidates.stream().min(Comparator
                .comparingDouble((Product p) -> Colours.deltaE(p.colourHex(), target)
                        - (Colours.isNeutral(p.colourHex()) ? 15 : 0)
                        - (occasion != null && occasion.equals(p.occasion()) ? 20 : 0))
                .thenComparing(Product::name));
    }

    private static String relation(DesignSpec s, Product p) {
        if (Colours.isNeutral(p.colourHex())) {
            return "is a neutral that lets the " + Colours.nearest(s.palette().primary()).name() + " lead";
        }
        String target = s.palette().accent() != null ? s.palette().accent() : s.palette().primary();
        return Colours.deltaE(p.colourHex(), target) < 25 ? "echoes your palette" : "adds a deliberate contrast";
    }

    private static Suggestion stylingSuggestion(String id, int priority, String what, Product p, String rationale,
                                                String path, Object value) {
        return new Suggestion(id, "STYLING", priority, "Add " + p.name() + " (₹" + p.priceInr().toPlainString() + ")",
                rationale + " From " + p.tenantName() + "'s catalogue.", List.of(new Patch(path, value)));
    }

    private static String words(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
