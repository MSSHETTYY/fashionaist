package ai.fashionaist.design;

import ai.fashionaist.catalogue.Product;
import ai.fashionaist.catalogue.ProductRepository;
import ai.fashionaist.shared.AiClient;
import ai.fashionaist.shared.Colours;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * "Make it a red velvet mermaid with gold heels": the AI service turns the sentence into patches, this
 * service applies them to the spec, picks real catalogue products for accessory requests, enforces the
 * design rules, and validates the result exactly like a manual edit. Nothing is saved: the Playground
 * shows the result and the customer can undo it.
 */
@Service
public class DesignPromptService {

    public record Result(DesignSpec spec, List<String> tags, List<String> changes, List<String> unknown,
                         BigDecimal estimatedPrice, String description) {
    }

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final AiClient ai;
    private final ProductRepository products;
    private final PriceEstimator prices;
    private final ObjectMapper json;
    private final Validator validator;

    public DesignPromptService(AiClient ai, ProductRepository products, PriceEstimator prices, ObjectMapper json,
                               Validator validator) {
        this.ai = ai;
        this.products = products;
        this.prices = prices;
        this.json = json;
        this.validator = validator;
    }

    public Result apply(String prompt, DesignSpec spec, List<String> tags) {
        AiClient.DesignEdit edit = ai.designEdit(prompt, spec, tags);
        Map<String, Object> tree = json.convertValue(spec, MAP);
        List<String> changes = new ArrayList<>(edit.changes() == null ? List.of() : edit.changes());

        for (Map<String, Object> p : edit.patches() == null ? List.<Map<String, Object>>of() : edit.patches()) {
            put(tree, String.valueOf(p.get("path")), p.get("value"));
        }
        for (AiClient.AccessoryRequest a : edit.accessories() == null ? List.<AiClient.AccessoryRequest>of() : edit.accessories()) {
            Optional<Product> pick = pickAccessory(a, String.valueOf(((Map<?, ?>) tree.get("palette")).get("primary")));
            if (pick.isPresent()) {
                Product p = pick.get();
                put(tree, a.path(), a.category().equals("JEWELLERY") ? List.of(p.id().toString()) : p.id().toString());
                String price = " (₹" + p.priceInr().stripTrailingZeros().toPlainString() + ")";
                boolean colourMatched = a.colour() == null || Colours.sameFamily(a.colour()).contains(p.colourName());
                changes.add(colourMatched ? "added " + p.name() + price
                        : "no " + a.colour() + " " + a.word() + " in the catalogue yet, so I picked " + p.name() + price
                          + " to go with the dress");
            } else {
                changes.add("no " + (a.colour() == null ? "" : a.colour() + " ") + a.word() + " in the catalogue yet");
            }
        }
        rules(tree, changes);

        DesignSpec next;
        try {
            next = json.convertValue(tree, DesignSpec.class);
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "That change doesn't make a valid design.");
        }
        Set<ConstraintViolation<DesignSpec>> violations = validator.validate(next);
        if (!violations.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "That change doesn't make a valid design: "
                    + violations.stream().map(v -> v.getPropertyPath() + " " + v.getMessage()).collect(Collectors.joining(", ")));
        }
        Set<String> allTags = new LinkedHashSet<>(tags == null ? List.of() : tags);
        allTags.addAll(edit.tags() == null ? List.of() : edit.tags());
        allTags.retainAll(DesignService.TAGS);
        return new Result(next, List.copyOf(allTags), changes, edit.unknown() == null ? List.of() : edit.unknown(),
                prices.estimateInr(next), DesignText.describe(next));
    }

    /** Garment rules the controls also enforce: lehengas are flared or full and floor-length; dupattas need a lehenga. */
    @SuppressWarnings("unchecked")
    static void rules(Map<String, Object> tree, List<String> changes) {
        boolean lehenga = "LEHENGA".equals(tree.get("garment"));
        if (lehenga && !List.of("A_LINE", "BALL_GOWN").contains(tree.get("silhouette"))) {
            tree.put("silhouette", "A_LINE");
            changes.add("lehengas are A-line or ball gown, so A-line was used");
        }
        if (lehenga && !"FLOOR".equals(tree.get("length"))) {
            tree.put("length", "FLOOR");
        }
        if ("EMPIRE".equals(tree.get("silhouette")) && !"EMPIRE".equals(tree.get("waistline"))) {
            tree.put("waistline", "EMPIRE");
        }
        if (!lehenga && tree.get("embellishments") instanceof List<?> list) {
            List<Object> fixed = new ArrayList<>();
            for (Object o : list) {
                Map<String, Object> emb = new LinkedHashMap<>((Map<String, Object>) o);
                if ("DUPATTA".equals(emb.get("zone"))) {
                    emb.put("zone", "BODICE");
                }
                fixed.add(emb);
            }
            tree.put("embellishments", fixed);
        }
    }

    /** The catalogue product for "silver heels": exact colour first, then the colour family, then the best match to the dress. */
    Optional<Product> pickAccessory(AiClient.AccessoryRequest a, String dressHex) {
        List<String> categories = a.category().equals("DUPATTA") ? List.of("DUPATTA", "OUTERWEAR") : List.of(a.category());
        List<Product> candidates = new ArrayList<>();
        for (String c : categories) {
            candidates.addAll(products.search(new ProductRepository.Filters(c, null, null, null, null, null, null, null, null, null),
                    0, 60).items());
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        // A specific item word ("jhumkas", "clutch", "juttis") beats colour: it's what the customer asked for.
        String stem = a.word().toLowerCase(Locale.ROOT).replaceAll("s$", "");
        List<Product> named = candidates.stream().filter(p -> p.name().toLowerCase(Locale.ROOT).contains(stem)).toList();
        if (!named.isEmpty()) {
            candidates = named;
            if (a.colour() == null || candidates.stream().noneMatch(p -> Colours.sameFamily(a.colour()).contains(p.colourName()))) {
                return Optional.of(candidates.getFirst());
            }
        }
        if (a.colour() != null) {
            Optional<Product> exact = candidates.stream().filter(p -> p.colourName().equals(a.colour())).findFirst();
            if (exact.isPresent()) {
                return exact;
            }
            List<String> family = Colours.sameFamily(a.colour());
            Optional<Product> near = candidates.stream().filter(p -> family.contains(p.colourName())).findFirst();
            if (near.isPresent()) {
                return near;
            }
        }
        String target = dressHex != null && dressHex.startsWith("#") ? dressHex : "#C0C0C0";
        return candidates.stream().min(Comparator.comparingDouble((Product p) -> Colours.deltaE(p.colourHex(), target)
                - (Colours.isNeutral(p.colourHex()) ? 15 : 0)));
    }

    @SuppressWarnings("unchecked")
    static void put(Map<String, Object> tree, String path, Object value) {
        String[] keys = path.split("\\.");
        Map<String, Object> node = tree;
        for (int i = 0; i < keys.length - 1; i++) {
            Object child = node.get(keys[i]);
            if (!(child instanceof Map<?, ?>)) {
                child = new LinkedHashMap<String, Object>();
                node.put(keys[i], child);
            }
            node = (Map<String, Object>) child;
        }
        node.put(keys[keys.length - 1], value);
    }
}
