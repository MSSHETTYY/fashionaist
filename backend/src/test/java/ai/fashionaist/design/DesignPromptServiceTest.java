package ai.fashionaist.design;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class DesignPromptServiceTest {

    @Test
    void putCreatesNestedPaths() {
        Map<String, Object> tree = new LinkedHashMap<>(Map.of("palette", new LinkedHashMap<>(Map.of("primary", "#000000"))));
        DesignPromptService.put(tree, "palette.accent", "#FFFFFF");
        DesignPromptService.put(tree, "styling.shoes", "p1");
        assertThat(tree.get("palette")).isEqualTo(Map.of("primary", "#000000", "accent", "#FFFFFF"));
        assertThat(tree.get("styling")).isEqualTo(Map.of("shoes", "p1"));
    }

    @Test
    void lehengaRulesAreEnforcedAndExplained() {
        Map<String, Object> tree = new LinkedHashMap<>(Map.of("garment", "LEHENGA", "silhouette", "MERMAID", "length", "KNEE",
                "waistline", "NATURAL", "embellishments", List.of()));
        List<String> changes = new ArrayList<>();
        DesignPromptService.rules(tree, changes);
        assertThat(tree).containsEntry("silhouette", "A_LINE").containsEntry("length", "FLOOR");
        assertThat(changes).anyMatch(c -> c.contains("A-line"));
    }

    @Test
    void dupattaEmbellishmentsMoveToTheBodiceOnAGown() {
        Map<String, Object> tree = new LinkedHashMap<>(Map.of("garment", "GOWN", "silhouette", "EMPIRE", "waistline", "NATURAL",
                "embellishments", List.of(Map.of("type", "SEQUINS", "zone", "DUPATTA"))));
        DesignPromptService.rules(tree, new ArrayList<>());
        assertThat(tree.get("embellishments")).isEqualTo(List.of(Map.of("type", "SEQUINS", "zone", "BODICE")));
        assertThat(tree).containsEntry("waistline", "EMPIRE"); // empire silhouette implies an empire waist
    }
}
