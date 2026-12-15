package ai.fashionaist.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class ColoursTest {

    @Test
    void nearestNamedColour() {
        assertThat(Colours.nearest("#F5C3C3").name()).isEqualTo("blush pink");
        assertThat(Colours.nearest("#2F8C58").name()).isEqualTo("emerald");
        assertThat(Colours.nearest("#000000").name()).isEqualTo("black");
    }

    @Test
    void deltaEIsZeroForSameColourAndLargeForOpposites() {
        assertThat(Colours.deltaE("#9CAF88", "#9CAF88")).isZero();
        assertThat(Colours.deltaE("#FFFFFF", "#000000")).isGreaterThan(99);
    }

    @Test
    void hueDistanceWrapsAroundTheWheel() {
        assertThat(Colours.hueDistance("#FF0000", "#FF0010")).isLessThan(5);
        assertThat(Colours.hueDistance("#FF0000", "#00FFFF")).isCloseTo(180, within(1.0));
    }

    @Test
    void rotateHueKeepsLightness() {
        String complement = Colours.rotateHue("#FF0000", 180);
        assertThat(complement).isEqualTo("#00FFFF");
    }

    @Test
    void metallicsAndWhitesAreNeutral() {
        assertThat(Colours.isNeutral("#C0C0C0")).isTrue();
        assertThat(Colours.isNeutral("#FFFFF0")).isTrue();
        assertThat(Colours.isNeutral("#E0218A")).isFalse();
    }

    @Test
    void colourFamiliesGroupShadesForSearchFallback() {
        assertThat(Colours.sameFamily("emerald")).contains("teal", "sage green", "mint", "emerald").doesNotContain("maroon");
        assertThat(Colours.sameFamily("maroon")).containsExactlyInAnyOrder("ruby red", "maroon");
        // Neutrals widen only to their own shade (charcoal for black), never to every dark or metallic colour.
        assertThat(Colours.sameFamily("black")).containsExactlyInAnyOrder("charcoal", "black");
        assertThat(Colours.sameFamily("gold")).containsExactly("gold");
    }

    @Test
    void rejectsMalformedHex() {
        assertThatThrownBy(() -> Colours.nearest("red")).isInstanceOf(IllegalArgumentException.class);
    }
}
