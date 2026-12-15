package ai.fashionaist.design;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class DesignService {

    /** Occasion and season tags. Challenges and the stylist read these. */
    public static final Set<String> TAGS = Set.of("WEDDING", "FESTIVE", "COCKTAIL", "CASUAL", "PARTY", "SUMMER", "WINTER");

    private final DesignRepository designs;
    private final PriceEstimator prices;
    private final ApplicationEventPublisher events;

    public DesignService(DesignRepository designs, PriceEstimator prices, ApplicationEventPublisher events) {
        this.designs = designs;
        this.prices = prices;
        this.events = events;
    }

    @Transactional
    public Design create(UUID owner, String name, DesignSpec spec, List<String> tags, UUID parentId) {
        UUID id = designs.insert(owner, cleanName(name, spec), parentId, cleanTags(tags), prices.estimateInr(spec), spec);
        Design design = designs.find(id).orElseThrow();
        events.publishEvent(new Design.Saved(design, true));
        return design;
    }

    @Transactional
    public Design update(UUID owner, UUID id, int expectedVersion, String name, DesignSpec spec, List<String> tags) {
        Design current = get(owner, id);
        if (current.version() != expectedVersion
                || !designs.update(id, owner, expectedVersion, cleanName(name, spec), cleanTags(tags), prices.estimateInr(spec), spec)) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED,
                    "Design was changed elsewhere (now at version " + designs.find(id).map(Design::version).orElse(0)
                            + "). Reload and apply your change again.");
        }
        Design saved = designs.find(id).orElseThrow();
        events.publishEvent(new Design.Saved(saved, false));
        return saved;
    }

    /** Remix: copy the current spec as a new design, lineage kept in parent_design_id. */
    @Transactional
    public Design duplicate(UUID owner, UUID id) {
        Design source = get(owner, id);
        DesignSpec s = source.spec();
        DesignSpec copy = new DesignSpec(s.schemaVersion(), s.garment(), s.silhouette(), s.neckline(), s.sleeves(), s.length(),
                s.waistline(), s.fabric(), s.palette(), s.embellishments(), s.styling(),
                new DesignSpec.Source(DesignSpec.SourceKind.REMIX, null, source.id().toString()));
        return create(owner, truncate(source.name() + " (copy)"), copy, source.tags(), source.id());
    }

    public Design get(UUID owner, UUID id) {
        return designs.findOwned(id, owner).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Design not found"));
    }

    public List<Design> list(UUID owner) {
        return designs.listOwned(owner);
    }

    public List<DesignRepository.VersionInfo> versions(UUID owner, UUID id) {
        get(owner, id);
        return designs.versions(id);
    }

    public DesignSpec specAt(UUID owner, UUID id, int version) {
        get(owner, id);
        return designs.specAt(id, version).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such version"));
    }

    static List<String> cleanTags(List<String> tags) {
        if (tags == null) {
            return List.of();
        }
        Set<String> out = new LinkedHashSet<>();
        for (String t : tags) {
            String u = t == null ? "" : t.trim().toUpperCase(Locale.ROOT);
            if (!TAGS.contains(u)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown tag '" + t + "'. Allowed: " + TAGS);
            }
            out.add(u);
        }
        return List.copyOf(out);
    }

    private static String cleanName(String name, DesignSpec spec) {
        if (name == null || name.isBlank()) {
            return truncate(DesignText.words(spec.fabric()) + " " + DesignText.words(spec.garment()));
        }
        return truncate(name.trim());
    }

    private static String truncate(String s) {
        return s.length() > 120 ? s.substring(0, 120) : s;
    }
}
