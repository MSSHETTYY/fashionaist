package ai.fashionaist.shared;

import java.util.Comparator;
import java.util.List;

/**
 * Colour maths shared by the stylist, the challenge engine and analytics: hex to CIELAB,
 * ΔE (CIE76), hue, and mapping any hex to the nearest named colour so swatches always carry a
 * name (accessibility) and demand can be aggregated by colour.
 */
public final class Colours {

    public record Named(String name, String hex) {
    }

    public static final List<Named> PALETTE = List.of(
            new Named("ivory", "#FFFFF0"),
            new Named("champagne", "#F7E7CE"),
            new Named("blush pink", "#F4C2C2"),
            new Named("dusty rose", "#D8A7B1"),
            new Named("coral", "#F08080"),
            new Named("ruby red", "#9B111E"),
            new Named("maroon", "#800000"),
            new Named("rani pink", "#E0218A"),
            new Named("marigold", "#EAA221"),
            new Named("mustard", "#D4A017"),
            new Named("sage green", "#9CAF88"),
            new Named("emerald", "#2E8B57"),
            new Named("mint", "#AAF0D1"),
            new Named("teal", "#008080"),
            new Named("powder blue", "#B0E0E6"),
            new Named("royal blue", "#4169E1"),
            new Named("midnight navy", "#1F2A44"),
            new Named("lavender", "#C8A2C8"),
            new Named("plum", "#673147"),
            new Named("silver", "#C0C0C0"),
            new Named("gold", "#D4AF37"),
            new Named("charcoal", "#36454F"),
            new Named("black", "#111111"),
            new Named("white", "#FFFFFF"));

    private Colours() {
    }

    /** Plain colour-family words for a palette name, so "emerald" and "teal" both match a "green" search. */
    public static String family(String name) {
        return switch (name) {
            case "sage green", "emerald", "mint" -> "green";
            case "teal" -> "green blue";
            case "powder blue", "royal blue", "midnight navy" -> "blue";
            case "blush pink", "dusty rose", "rani pink" -> "pink";
            case "coral" -> "pink orange";
            case "ruby red", "maroon" -> "red";
            case "marigold", "mustard" -> "yellow orange";
            case "lavender", "plum" -> "purple";
            case "gold", "silver" -> "metallic";
            case "ivory", "champagne", "white" -> "white cream neutral";
            case "charcoal", "black" -> "black dark neutral";
            default -> "";
        };
    }

    /** Palette colours sharing a family word with the given colour (emerald -> sage green, emerald, mint, teal). */
    public static List<String> sameFamily(String name) {
        java.util.Set<String> words = new java.util.HashSet<>(List.of(family(name).split(" ")));
        words.removeAll(java.util.Set.of("", "neutral", "dark", "metallic"));
        if (words.isEmpty()) {
            return List.of(name);
        }
        return PALETTE.stream().map(Named::name)
                .filter(n -> java.util.Arrays.stream(family(n).split(" ")).anyMatch(words::contains)).toList();
    }

    public static Named nearest(String hex) {
        double[] lab = lab(hex);
        return PALETTE.stream().min(Comparator.comparingDouble(n -> deltaE(lab, lab(n.hex())))).orElseThrow();
    }

    public static double deltaE(String a, String b) {
        return deltaE(lab(a), lab(b));
    }

    /** Distance in the a*b* (chroma/hue) plane only: light and dark shades of one hue stay close. */
    public static double chromaticDistance(String a, String b) {
        double[] x = lab(a);
        double[] y = lab(b);
        return Math.hypot(x[1] - y[1], x[2] - y[2]);
    }

    /** Hue angle in degrees (HSL), 0–360. */
    public static double hue(String hex) {
        int[] rgb = rgb(hex);
        double r = rgb[0] / 255.0, g = rgb[1] / 255.0, b = rgb[2] / 255.0;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        double d = max - min;
        if (d == 0) {
            return 0;
        }
        double h;
        if (max == r) {
            h = ((g - b) / d) % 6;
        } else if (max == g) {
            h = (b - r) / d + 2;
        } else {
            h = (r - g) / d + 4;
        }
        h *= 60;
        return h < 0 ? h + 360 : h;
    }

    /** HSL saturation 0–1; near-zero means a neutral (white, grey, black, silver). */
    public static double saturation(String hex) {
        int[] rgb = rgb(hex);
        double r = rgb[0] / 255.0, g = rgb[1] / 255.0, b = rgb[2] / 255.0;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        double l = (max + min) / 2;
        double d = max - min;
        return d == 0 ? 0 : d / (1 - Math.abs(2 * l - 1));
    }

    public static boolean isNeutral(String hex) {
        return saturation(hex) < 0.12 || nearest(hex).name().matches("ivory|champagne|silver|gold|charcoal|black|white");
    }

    public static double hueDistance(String a, String b) {
        double d = Math.abs(hue(a) - hue(b)) % 360;
        return d > 180 ? 360 - d : d;
    }

    /** Hex for a colour rotated on the hue wheel, keeping saturation and lightness. */
    public static String rotateHue(String hex, double degrees) {
        int[] rgb = rgb(hex);
        double r = rgb[0] / 255.0, g = rgb[1] / 255.0, b = rgb[2] / 255.0;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        double l = (max + min) / 2;
        double s = saturation(hex);
        double h = ((hue(hex) + degrees) % 360 + 360) % 360;
        double c = (1 - Math.abs(2 * l - 1)) * s;
        double x = c * (1 - Math.abs((h / 60) % 2 - 1));
        double m = l - c / 2;
        double[] p = h < 60 ? new double[]{c, x, 0} : h < 120 ? new double[]{x, c, 0}
                : h < 180 ? new double[]{0, c, x} : h < 240 ? new double[]{0, x, c}
                : h < 300 ? new double[]{x, 0, c} : new double[]{c, 0, x};
        return String.format("#%02X%02X%02X", clamp((p[0] + m) * 255), clamp((p[1] + m) * 255), clamp((p[2] + m) * 255));
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }

    static int[] rgb(String hex) {
        if (hex == null || !hex.matches("^#[0-9A-Fa-f]{6}$")) {
            throw new IllegalArgumentException("Not a #RRGGBB colour: " + hex);
        }
        int v = Integer.parseInt(hex.substring(1), 16);
        return new int[]{(v >> 16) & 0xFF, (v >> 8) & 0xFF, v & 0xFF};
    }

    /** CIELAB (D65): [L*, a*, b*]. L* is perceived lightness, 0–100. */
    public static double[] lab(String hex) {
        int[] rgb = rgb(hex);
        double r = linear(rgb[0]), g = linear(rgb[1]), b = linear(rgb[2]);
        double x = (r * 0.4124 + g * 0.3576 + b * 0.1805) / 0.95047;
        double y = (r * 0.2126 + g * 0.7152 + b * 0.0722);
        double z = (r * 0.0193 + g * 0.1192 + b * 0.9505) / 1.08883;
        double fx = f(x), fy = f(y), fz = f(z);
        return new double[]{116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)};
    }

    private static double deltaE(double[] a, double[] b) {
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2));
    }

    private static double linear(int c) {
        double v = c / 255.0;
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static double f(double t) {
        return t > 0.008856 ? Math.cbrt(t) : (7.787 * t) + 16.0 / 116;
    }
}
