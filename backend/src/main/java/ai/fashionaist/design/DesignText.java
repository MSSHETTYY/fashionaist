package ai.fashionaist.design;

import ai.fashionaist.shared.Colours;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * DesignSpec as an English sentence. Used three ways: the aria-live summary idea on the frontend,
 * the query text for "shop the closest match" (embedded like any product), and context for the assistant.
 */
public final class DesignText {

    private DesignText() {
    }

    public static String describe(DesignSpec s) {
        String colour = Colours.nearest(s.palette().primary()).name();
        String fabric = words(s.fabric());
        StringBuilder sb = new StringBuilder("A ").append(lengthWords(s.length())).append(' ')
                .append(colour).append(' ').append(fabric).append(' ');
        if (s.garment() == DesignSpec.Garment.LEHENGA) {
            sb.append("lehenga with a ").append(s.silhouette() == DesignSpec.Silhouette.BALL_GOWN ? "voluminous" : "flared")
                    .append(" skirt and a blouse with a ");
        } else {
            sb.append(words(s.silhouette()).replace(' ', '-')).append(" gown with a ");
        }
        sb.append(words(s.neckline())).append(" neckline, ").append(sleeveWords(s.sleeves())).append(" and ")
                .append(article(words(s.waistline()))).append(' ').append(words(s.waistline())).append(" waist");
        if (s.palette().accent() != null) {
            sb.append(", accented in ").append(Colours.nearest(s.palette().accent()).name());
        }
        if (!s.embellishments().isEmpty()) {
            List<String> parts = new ArrayList<>();
            for (DesignSpec.Embellishment e : s.embellishments()) {
                parts.add(words(e.type()) + " on the " + words(e.zone()));
            }
            sb.append(", with ").append(String.join(" and ", parts));
        }
        return sb.append('.').toString();
    }

    private static final Map<DesignSpec.Length, String> LENGTHS = Map.of(
            DesignSpec.Length.KNEE, "knee-length", DesignSpec.Length.MIDI, "midi",
            DesignSpec.Length.ANKLE, "ankle-length", DesignSpec.Length.FLOOR, "floor-length");

    private static String lengthWords(DesignSpec.Length l) {
        return LENGTHS.get(l);
    }

    private static String sleeveWords(DesignSpec.Sleeves s) {
        return s == DesignSpec.Sleeves.SLEEVELESS ? "no sleeves" : words(s) + " sleeves";
    }

    private static String article(String next) {
        return "aeiou".indexOf(next.charAt(0)) >= 0 ? "an" : "a";
    }

    static String words(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
