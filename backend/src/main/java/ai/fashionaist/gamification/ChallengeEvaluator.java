package ai.fashionaist.gamification;

import ai.fashionaist.design.Design;
import ai.fashionaist.design.DesignSpec;
import ai.fashionaist.shared.Colours;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Evaluates a challenge rule (stored as JSON data) against a saved design and the user's other designs.
 * Pure: no I/O, so every rule is unit-tested directly. The client never claims completion.
 */
public final class ChallengeEvaluator {

    public record Result(boolean passed, String reason) {
        static Result pass(String reason) {
            return new Result(true, reason);
        }

        static Result fail(String reason) {
            return new Result(false, reason);
        }
    }

    private ChallengeEvaluator() {
    }

    public static Result evaluate(Map<String, Object> rule, Design design, List<Design> userDesigns) {
        DesignSpec s = design.spec();
        String type = String.valueOf(rule.get("type"));
        return switch (type) {
            case "MONOCHROME" -> monochrome(s, number(rule, "maxDeltaE", 10));
            case "PRICE_BELOW" -> priceBelow(design, String.valueOf(rule.get("garment")), number(rule, "maxPrice", 0));
            case "FULLY_STYLED" -> fullyStyled(design, String.valueOf(rule.get("tag")));
            case "SAME_FABRIC_COUNT" -> sameFabric(s, userDesigns, (int) number(rule, "count", 3));
            case "TAGGED_COLLECTION" -> collection(userDesigns, String.valueOf(rule.get("tag")),
                    (int) number(rule, "count", 3), (int) number(rule, "garmentTypes", 1));
            default -> Result.fail("Unknown challenge rule " + type);
        };
    }

    /** One hue: accent in the same hue family as the primary (lighter/darker shades allowed), or no accent. */
    static Result monochrome(DesignSpec s, double maxDeltaE) {
        String p = s.palette().primary();
        String a = s.palette().accent();
        if (a == null) {
            return Result.pass("A single-colour palette is monochrome by definition.");
        }
        double chroma = Colours.chromaticDistance(p, a);
        boolean sameHue = !Colours.isNeutral(p) && !Colours.isNeutral(a) && Colours.hueDistance(p, a) <= 15;
        if (chroma < maxDeltaE || sameHue) {
            return Result.pass("Primary and accent are shades of one hue.");
        }
        return Result.fail("The accent (" + Colours.nearest(a).name() + ") is a different hue from the primary ("
                + Colours.nearest(p).name() + "). Pick a lighter or darker shade of the same colour.");
    }

    static Result priceBelow(Design d, String garment, double maxPrice) {
        if (!d.spec().garment().name().equals(garment)) {
            return Result.fail("This challenge needs a " + garment.toLowerCase() + ".");
        }
        if (d.estimatedPrice().compareTo(BigDecimal.valueOf(maxPrice)) >= 0) {
            return Result.fail("The estimate is ₹" + d.estimatedPrice().toPlainString() + "; it must be under ₹" + (long) maxPrice + ".");
        }
        return Result.pass("Estimate ₹" + d.estimatedPrice().toPlainString() + " is under ₹" + (long) maxPrice + ".");
    }

    static Result fullyStyled(Design d, String tag) {
        if (!d.tags().contains(tag)) {
            return Result.fail("Tag the design " + tag + " first.");
        }
        DesignSpec.Styling st = d.spec().styling();
        boolean complete = st != null && st.shoes() != null && st.bag() != null && st.jewellery() != null && !st.jewellery().isEmpty();
        return complete ? Result.pass("Shoes, bag and jewellery are all chosen.")
                : Result.fail("Add shoes, a bag and jewellery in the styling studio.");
    }

    static Result sameFabric(DesignSpec s, List<Design> all, int count) {
        long n = all.stream().filter(d -> d.spec().fabric() == s.fabric()).count();
        return n >= count ? Result.pass(n + " designs in " + s.fabric().name().toLowerCase() + ".")
                : Result.fail("You have " + n + " of " + count + " designs in " + s.fabric().name().toLowerCase() + ".");
    }

    static Result collection(List<Design> all, String tag, int count, int garmentTypes) {
        List<Design> tagged = all.stream().filter(d -> d.tags().contains(tag)).toList();
        long types = tagged.stream().map(d -> d.spec().garment()).distinct().count();
        if (tagged.size() < count) {
            return Result.fail("You have " + tagged.size() + " of " + count + " designs tagged " + tag + ".");
        }
        if (types < garmentTypes) {
            return Result.fail("Use at least " + garmentTypes + " garment types (gown and lehenga).");
        }
        return Result.pass(tagged.size() + " " + tag.toLowerCase() + " designs across " + types + " garment types.");
    }

    private static double number(Map<String, Object> rule, String key, double fallback) {
        Object v = rule.get(key);
        return v instanceof Number n ? n.doubleValue() : fallback;
    }
}
