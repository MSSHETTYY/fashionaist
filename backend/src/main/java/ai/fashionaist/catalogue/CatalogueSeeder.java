package ai.fashionaist.catalogue;

import ai.fashionaist.shared.Colours;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Seeds a curated demo catalogue for the two demo retailers. Every product has a real photo
 * (frontend/public/catalogue, free Unsplash images) and its name, colour, silhouette and description
 * describe what that photo actually shows. Product names, prices and retailers are fictional.
 *
 * <p>Idempotent: a tenant that already has products is left alone. Embeddings are filled in later by the
 * {@link ai.fashionaist.assistant.EmbeddingIndexer}, so seeding works while the AI service is down.
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "fashionaist.demo.seed", havingValue = "true")
class CatalogueSeeder implements ApplicationRunner {

    record Item(String image, String category, String garment, String silhouette, String fabric, String colour,
                        String occasion, int price, String name, String description) {
    }

    private static Item gown(String image, String silhouette, String fabric, String colour, String occasion, int price,
                             String name, String description) {
        return new Item(image, "GOWN", "GOWN", silhouette, fabric, colour, occasion, price, name, description);
    }

    private static Item lehenga(String image, String silhouette, String fabric, String colour, String occasion, int price,
                                String name, String description) {
        return new Item(image, "LEHENGA", "LEHENGA", silhouette, fabric, colour, occasion, price, name, description);
    }

    private static Item acc(String image, String category, String colour, String occasion, int price, String name,
                            String description) {
        return new Item(image, category, null, null, null, colour, occasion, price, name, description);
    }

    static final List<Item> AURORA = List.of(
            gown("gown-noir-ruffle", "BALL_GOWN", "CHIFFON", "black", "PARTY", 14500, "Noir Tiered Ruffle Gown",
                    "A dramatic black high-low gown with cascading tiered ruffles, an off-shoulder neckline and a sweeping train."),
            gown("gown-powder-blue-ball", "BALL_GOWN", "SATIN", "powder blue", "WEDDING", 16800, "Powder Blue Satin Ball Gown",
                    "A fairytale powder-blue satin ball gown with puff sleeves, a fitted bodice and a full, floor-sweeping skirt."),
            gown("gown-celeste-bow", "BALL_GOWN", "SATIN", "powder blue", "WEDDING", 15900, "Celeste Bow-Back Ball Gown",
                    "A pale-blue satin ball gown with a sculpted bow at the back, puff sleeves and a voluminous skirt."),
            gown("gown-silver-sequin", "SHEATH", "SATIN", "silver", "PARTY", 12900, "Silver Sequin Column Gown",
                    "A shimmering silver sequinned column gown with long sleeves and an open back. Sleek and glamorous."),
            gown("gown-emerald-glitter", "A_LINE", "CHIFFON", "emerald", "PARTY", 11500, "Emerald Glitter A-Line Gown",
                    "An emerald-green glitter tulle A-line gown with a V-neck, thin straps and a flowing floor-length skirt."),
            gown("gown-maroon-petal", "A_LINE", "CHIFFON", "maroon", "COCKTAIL", 13200, "Maroon Tulle Petal Gown",
                    "A strapless maroon corset gown with 3D floral appliqué and a sheer, flowing tulle overskirt."),
            gown("gown-gilded-ball", "BALL_GOWN", "SILK", "gold", "WEDDING", 24000, "Gilded Couture Ball Gown",
                    "A gold couture ball gown, hand-beaded all over, with a fitted bodice and a full structured skirt."),
            gown("gown-lavender-tulle", "BALL_GOWN", "CHIFFON", "lavender", "WEDDING", 18500, "Lavender Embellished Tulle Gown",
                    "A lavender off-shoulder tulle gown scattered with floral embellishment and crystals, made for receptions."),
            gown("gown-plum-satin", "A_LINE", "SATIN", "plum", "COCKTAIL", 9800, "Plum Satin Slit Gown",
                    "A deep-plum satin gown with a beaded V-neck bodice and a thigh-high slit."),
            gown("gown-ruby-mermaid", "MERMAID", "VELVET", "ruby red", "PARTY", 13900, "Ruby Mermaid Gown",
                    "A ruby-red velvet mermaid gown with a halter neckline, a sculpted silhouette and a dramatic train."),
            gown("gown-ivory-lace", "SHEATH", "SILK", "ivory", "WEDDING", 17500, "Ivory Lace Column Gown",
                    "A strapless ivory lace column gown with a corset bodice. Timeless for a wedding or reception."),
            acc("shoes-ivory-pumps", "SHOES", "ivory", "WEDDING", 2999, "Ivory Pointed Pumps",
                    "Classic ivory pointed-toe pumps with a slim 9 cm heel."),
            acc("shoes-rani-stilettos", "SHOES", "rani pink", "PARTY", 3299, "Rani Pink Patent Stilettos",
                    "Glossy rani-pink patent stilettos that make a statement with neutral or jewel-tone outfits."),
            acc("shoes-ruby-pumps", "SHOES", "ruby red", "COCKTAIL", 3499, "Ruby Suede Pumps",
                    "Ruby-red suede pumps with a pointed toe; the classic evening heel."),
            acc("shoes-blue-floral", "SHOES", "royal blue", "PARTY", 2799, "Blue Floral Print Pumps",
                    "Royal-blue pumps printed with pink florals, for playful party looks."),
            acc("bag-silver-quilted", "BAG", "silver", "COCKTAIL", 2199, "Silver Quilted Box Clutch",
                    "A quilted metallic-silver box clutch with a clasp; fits a phone and lipstick."),
            acc("bag-ivory-beaded", "BAG", "ivory", "WEDDING", 2499, "Ivory Beaded Clutch",
                    "A hand-beaded ivory clutch that pairs with pastel gowns and lehengas."),
            acc("bag-champagne-pleated", "BAG", "champagne", "PARTY", 2899, "Champagne Pleated Bag",
                    "A sculptural champagne pleated bag with a curved top handle."),
            acc("jewellery-ruby-teardrop", "JEWELLERY", "ruby red", "COCKTAIL", 1899, "Ruby Teardrop Earrings",
                    "Teardrop earrings with ruby-red stones framed in silver crystals; best with off-shoulder and halter necklines."));

    static final List<Item> SAFFRON = List.of(
            lehenga("lehenga-maroon-bridal", "BALL_GOWN", "SILK", "maroon", "WEDDING", 48000, "Maroon Bridal Lehenga",
                    "A maroon bridal lehenga with dense gold zardozi embroidery, a voluminous skirt and a matching veil dupatta."),
            lehenga("lehenga-blush-embroidered", "A_LINE", "CHIFFON", "blush pink", "WEDDING", 32000, "Blush Embroidered Lehenga",
                    "A blush-pink lehenga covered in tonal sequin and thread embroidery, with a sheer matching dupatta. Ideal for engagements."),
            lehenga("lehenga-rani-garden", "BALL_GOWN", "SILK", "rani pink", "FESTIVE", 28500, "Rani Pink Garden Lehenga",
                    "A rani-pink silk lehenga with a teal blouse, gold borders and a red dupatta: a festive colour story."),
            lehenga("lehenga-teal-flare", "A_LINE", "SILK", "teal", "FESTIVE", 21000, "Teal Flared Lehenga",
                    "A teal silk lehenga with a dramatic flared skirt and an embellished blouse, made for sangeet nights."),
            lehenga("lehenga-ruby-silk", "A_LINE", "SILK", "ruby red", "WEDDING", 19500, "Ruby Silk Lehenga",
                    "A ruby-red silk lehenga with an embroidered three-quarter-sleeve blouse and a softly flowing skirt."),
            lehenga("lehenga-marigold-haldi", "A_LINE", "SILK", "marigold", "FESTIVE", 26000, "Marigold Haldi Lehenga",
                    "A marigold brocade lehenga with gold work, paired with a maroon embroidered dupatta. Perfect for haldi."),
            lehenga("lehenga-mustard-skirt", "A_LINE", "CHIFFON", "mustard", "FESTIVE", 8900, "Mustard Flare Lehenga",
                    "A light mustard flared lehenga skirt with a white crop blouse and a blush dupatta. Easy to dance in."),
            acc("shoes-marigold-juttis", "SHOES", "marigold", "FESTIVE", 1499, "Marigold Embroidered Juttis",
                    "Handmade juttis with marigold embroidery and floral threadwork; comfortable for long ceremonies."),
            acc("shoes-teal-juttis", "SHOES", "teal", "FESTIVE", 1399, "Teal Pom-Pom Juttis",
                    "Teal embroidered juttis with silver embellishment and pom-poms, for mehendi and sangeet."),
            acc("shoes-ivory-juttis", "SHOES", "ivory", "WEDDING", 1799, "Ivory Wedding Juttis",
                    "Ivory embroidered wedding juttis that go with any bridal or guest lehenga."),
            acc("jewellery-temple-gold", "JEWELLERY", "gold", "WEDDING", 5499, "Temple Gold Necklace Set",
                    "A temple-style gold necklace with ruby accents and matching earrings; pairs with sweetheart and boat necklines."),
            acc("jewellery-oxidised-jhumkas", "JEWELLERY", "silver", "FESTIVE", 899, "Oxidised Two-Tone Jhumkas",
                    "Oxidised silver jhumkas with gold tones and bead drops, for a boho festive look."),
            acc("dupatta-sage-rani", "DUPATTA", "sage green", "FESTIVE", 2299, "Sage Dupatta with Rani Border",
                    "A sage-green dupatta with a rich rani-pink embroidered border."),
            acc("dupatta-black-embroidered", "DUPATTA", "black", "PARTY", 1999, "Black Embroidered Dupatta",
                    "A black dupatta with fine white embroidery; adds contrast to pastel and grey outfits."));

    private final JdbcTemplate jdbc;
    private final ProductRepository products;

    CatalogueSeeder(JdbcTemplate jdbc, ProductRepository products) {
        this.jdbc = jdbc;
        this.products = products;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedTenant("aurora-couture", "AUR", AURORA);
        seedTenant("saffron-threads", "SAF", SAFFRON);
    }

    private void seedTenant(String slug, String skuPrefix, List<Item> items) {
        UUID tenant = jdbc.queryForObject("SELECT id FROM tenants WHERE slug = ?", UUID.class, slug);
        Integer existing = jdbc.queryForObject("SELECT count(*) FROM products WHERE tenant_id = ?", Integer.class, tenant);
        if (existing != null && existing > 0) {
            return;
        }
        int n = 1;
        for (Item it : items) {
            Colours.Named colour = Colours.PALETTE.stream().filter(c -> c.name().equals(it.colour())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown palette colour " + it.colour()));
            products.insert(tenant, new ProductInput(String.format("%s-%03d", skuPrefix, n++), it.name(), it.description(),
                    it.category(), it.garment(), it.silhouette(), it.fabric(), colour.name(), colour.hex(), it.occasion(),
                    BigDecimal.valueOf(it.price()), "/catalogue/" + it.image() + ".jpg"));
        }
    }
}
