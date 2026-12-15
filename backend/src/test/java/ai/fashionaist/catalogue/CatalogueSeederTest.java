package ai.fashionaist.catalogue;

import ai.fashionaist.shared.Colours;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Every seeded product must have a bundled photo and valid attributes, or the demo catalogue breaks visibly. */
class CatalogueSeederTest {

    private static final Path PHOTOS = Path.of("..", "frontend", "public", "catalogue");

    @Test
    void everyProductHasABundledPhotoAndPaletteColour() {
        List<CatalogueSeeder.Item> all = new ArrayList<>(CatalogueSeeder.AURORA);
        all.addAll(CatalogueSeeder.SAFFRON);
        assertThat(all).hasSizeGreaterThanOrEqualTo(30);
        for (CatalogueSeeder.Item it : all) {
            assertThat(Files.exists(PHOTOS.resolve(it.image() + ".jpg"))).as("photo for " + it.name()).isTrue();
            assertThat(Colours.PALETTE).extracting(Colours.Named::name).as(it.name()).contains(it.colour());
            assertThat(Product.CATEGORIES).contains(it.category());
            assertThat(Product.OCCASIONS).contains(it.occasion());
            if (it.garment() != null) {
                assertThat(it.silhouette()).as(it.name()).isNotNull();
                assertThat(it.fabric()).as(it.name()).isNotNull();
            }
        }
        assertThat(all).extracting(CatalogueSeeder.Item::image).doesNotHaveDuplicates();
    }
}
