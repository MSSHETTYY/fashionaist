package ai.fashionaist.imaging;

import ai.fashionaist.catalogue.Product;
import ai.fashionaist.catalogue.ProductRepository;
import ai.fashionaist.design.DesignSpec;
import ai.fashionaist.design.DesignSpec.*;
import ai.fashionaist.shared.AiClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class ImageAnalysisService {

    private static final Logger LOG = LoggerFactory.getLogger(ImageAnalysisService.class);

    private final ImageAnalysisRepository repo;
    private final ImageStorage storage;
    private final AiClient ai;
    private final ProductRepository products;
    private final Duration retention;

    public ImageAnalysisService(ImageAnalysisRepository repo, ImageStorage storage, AiClient ai, ProductRepository products,
                                @Value("${fashionaist.storage.retention-days:30}") long retentionDays) {
        this.repo = repo;
        this.storage = storage;
        this.ai = ai;
        this.products = products;
        this.retention = Duration.ofDays(retentionDays);
    }

    public UUID upload(UUID owner, byte[] bytes) {
        if (bytes.length == 0 || bytes.length > ImageStorage.MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Images must be between 1 byte and 8 MB");
        }
        String type = ImageStorage.sniffContentType(bytes);
        if (type == null) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Only JPEG, PNG and WebP images are accepted");
        }
        String key = storage.store(owner, bytes, type);
        return repo.insertImage(owner, key, type, bytes.length, ImageStorage.sha256(bytes));
    }

    /** Returns the job and whether it was answered from the cache (no AI call needed). */
    public record Started(UUID jobId, boolean cached) {
    }

    public Started start(UUID owner, UUID imageId) {
        ImageAnalysisRepository.Image image = repo.findImage(imageId)
                .filter(i -> i.ownerId().equals(owner))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Image not found"));
        Optional<ImageAnalysisRepository.Job> cached = repo.latestDoneForSha(image.sha256());
        if (cached.isPresent()) {
            return new Started(repo.insertCachedJob(owner, imageId, cached.get()), true);
        }
        return new Started(repo.insertJob(owner, imageId, image.sha256()), false);
    }

    /** Runs on the async executor. One retry, then FAILED with a reason the UI can show. */
    @Async
    public void analyse(UUID jobId) {
        ImageAnalysisRepository.Job job = repo.findJob(jobId).orElseThrow();
        repo.markRunning(jobId);
        String url = storage.signedUrl(job.imageId(), 120);
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                Map<String, Object> result = ai.analyseImage(url, job.sha256());
                if (!(result.get("attributes") instanceof Map<?, ?>) || !(result.get("colours") instanceof List<?>)) {
                    throw new IllegalStateException("AI response is missing attributes or colours");
                }
                repo.markDone(jobId, String.valueOf(result.get("provider")), Boolean.TRUE.equals(result.get("simulated")), result);
                return;
            } catch (RuntimeException e) {
                LOG.warn("Analysis {} attempt {} failed: {}", jobId, attempt, e.getMessage());
                if (attempt == 2) {
                    repo.markFailed(jobId, "Image analysis is unavailable right now. Please try again in a minute.");
                }
            }
        }
    }

    public ImageAnalysisRepository.Job job(UUID owner, UUID jobId) {
        return repo.findOwnedJob(jobId, owner).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found"));
    }

    /** Catalogue garments closest to what the photo shows, by embedding a sentence built from the attributes. */
    public List<Product.Scored> matches(ImageAnalysisRepository.Job job, Map<String, String> corrections) {
        if (!"DONE".equals(job.status())) {
            return List.of();
        }
        Map<String, String> v = values(job, corrections);
        StringBuilder q = new StringBuilder();
        colours(job).stream().findFirst().ifPresent(c -> q.append(c.get("name")).append(' '));
        q.append(word(v.get("fabric"))).append(' ').append(word(v.get("silhouette"))).append(' ')
                .append(word(v.get("garment"))).append(" with ").append(word(v.get("neckline"))).append(" neckline and ")
                .append(word(v.get("sleeves"))).append(" sleeves, ").append(word(v.get("length"))).append(" length");
        try {
            return products.nearest(ai.embedQuery(q.toString()), List.of("GOWN", "LEHENGA"), 6);
        } catch (AiClient.AiUnavailableException e) {
            return List.of();
        }
    }

    /**
     * "Design my own version": the analysis plus the customer's corrections, as a DesignSpec the
     * Playground opens pre-filled. Unknown values fall back to safe defaults rather than failing.
     */
    public DesignSpec draftSpec(ImageAnalysisRepository.Job job, Map<String, String> corrections) {
        if (!"DONE".equals(job.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Analysis is not finished yet");
        }
        Map<String, String> v = values(job, corrections);
        Garment garment = parse(Garment.class, v.get("garment"), Garment.GOWN);
        Silhouette silhouette = parse(Silhouette.class, v.get("silhouette"), Silhouette.A_LINE);
        if (garment == Garment.LEHENGA && silhouette != Silhouette.BALL_GOWN) {
            silhouette = Silhouette.A_LINE; // lehenga skirts are flared or full
        }
        List<Map<String, Object>> colours = colours(job);
        String primary = colours.isEmpty() ? "#F4C2C2" : String.valueOf(colours.get(0).get("hex"));
        String accent = colours.size() < 2 ? null : String.valueOf(colours.get(1).get("hex"));
        return new DesignSpec(DesignSpec.CURRENT_SCHEMA_VERSION, garment, silhouette,
                parse(Neckline.class, v.get("neckline"), Neckline.SWEETHEART),
                parse(Sleeves.class, v.get("sleeves"), Sleeves.CAP),
                parse(Length.class, v.get("length"), Length.FLOOR),
                silhouette == Silhouette.EMPIRE ? Waistline.EMPIRE : Waistline.NATURAL,
                parse(Fabric.class, v.get("fabric"), Fabric.SATIN),
                new Palette(primary.toUpperCase(), accent == null ? null : accent.toUpperCase()),
                List.of(), null, new Source(SourceKind.INSPIRATION, job.id().toString(), null));
    }

    /** Privacy: photos are deleted after the retention period (30 days by default). */
    @Scheduled(cron = "${fashionaist.storage.retention-cron:0 30 3 * * *}")
    public void purgeExpired() {
        for (ImageAnalysisRepository.Image image : repo.imagesOlderThan(Instant.now().minus(retention))) {
            storage.delete(image.storageKey());
            repo.deleteImage(image.id());
        }
    }

    public void deleteImage(UUID owner, UUID imageId) {
        ImageAnalysisRepository.Image image = repo.findImage(imageId).filter(i -> i.ownerId().equals(owner))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Image not found"));
        storage.delete(image.storageKey());
        repo.deleteImage(image.id());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> values(ImageAnalysisRepository.Job job, Map<String, String> corrections) {
        Map<String, String> out = new HashMap<>();
        Object attrs = job.result() == null ? null : job.result().get("attributes");
        if (attrs instanceof Map<?, ?> m) {
            m.forEach((k, a) -> {
                if (a instanceof Map<?, ?> guess && guess.get("value") != null) {
                    out.put(k.toString(), guess.get("value").toString());
                }
            });
        }
        if (corrections != null) {
            corrections.forEach((k, val) -> {
                if (val != null && !val.isBlank()) {
                    out.put(k, val.trim().toUpperCase(Locale.ROOT));
                }
            });
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> colours(ImageAnalysisRepository.Job job) {
        Object c = job.result() == null ? null : job.result().get("colours");
        return c instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, E fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static String word(String v) {
        return v == null ? "" : v.toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
