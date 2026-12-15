package ai.fashionaist.imaging;

import ai.fashionaist.catalogue.Product;
import ai.fashionaist.design.DesignSpec;
import ai.fashionaist.shared.CurrentUser;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class ImageController {

    private final ImageAnalysisService service;
    private final ImageAnalysisRepository repo;
    private final ImageStorage storage;

    public ImageController(ImageAnalysisService service, ImageAnalysisRepository repo, ImageStorage storage) {
        this.service = service;
        this.repo = repo;
        this.storage = storage;
    }

    public record Uploaded(UUID imageId) {
    }

    @PostMapping(path = "/api/v1/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Uploaded upload(@RequestParam("file") MultipartFile file, @AuthenticationPrincipal Jwt jwt) throws IOException {
        return new Uploaded(service.upload(CurrentUser.of(jwt).id(), file.getBytes()));
    }

    @DeleteMapping("/api/v1/images/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.deleteImage(CurrentUser.of(jwt).id(), id);
    }

    public record StartAnalysis(@NotNull UUID imageId) {
    }

    public record JobView(UUID jobId, String status, String provider, Boolean simulated, Object attributes,
                          Object colours, String error, Instant createdAt, List<Product.Scored> matches) {
    }

    /** 202 + job id; the client polls GET until DONE. A cache hit comes back DONE immediately. */
    @PostMapping("/api/v1/image-analysis")
    public ResponseEntity<JobView> start(@RequestBody @jakarta.validation.Valid StartAnalysis body, @AuthenticationPrincipal Jwt jwt) {
        UUID owner = CurrentUser.of(jwt).id();
        ImageAnalysisService.Started started = service.start(owner, body.imageId());
        if (!started.cached()) {
            service.analyse(started.jobId());
        }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(view(service.job(owner, started.jobId()), Map.of(), false));
    }

    @GetMapping("/api/v1/image-analysis/{jobId}")
    public JobView get(@PathVariable UUID jobId, @AuthenticationPrincipal Jwt jwt) {
        return view(service.job(CurrentUser.of(jwt).id(), jobId), Map.of(), true);
    }

    public record Corrections(Map<String, String> corrections) {
    }

    /** Matches re-ranked after the customer corrected uncertain attributes. */
    @PostMapping("/api/v1/image-analysis/{jobId}/matches")
    public List<Product.Scored> matches(@PathVariable UUID jobId, @RequestBody(required = false) Corrections body,
                                        @AuthenticationPrincipal Jwt jwt) {
        return service.matches(service.job(CurrentUser.of(jwt).id(), jobId), body == null ? Map.of() : body.corrections());
    }

    @PostMapping("/api/v1/image-analysis/{jobId}/draft-spec")
    public DesignSpec draft(@PathVariable UUID jobId, @RequestBody(required = false) Corrections body,
                            @AuthenticationPrincipal Jwt jwt) {
        return service.draftSpec(service.job(CurrentUser.of(jwt).id(), jobId), body == null ? Map.of() : body.corrections());
    }

    /** Only for the AI service: no JWT, but a short-lived HMAC signature over id + expiry. */
    @GetMapping("/internal/images/{id}")
    public ResponseEntity<byte[]> internal(@PathVariable UUID id, @RequestParam long exp, @RequestParam String sig) {
        if (!storage.verify(id, exp, sig)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        ImageAnalysisRepository.Image image = repo.findImage(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType())).body(storage.read(image.storageKey()));
    }

    private JobView view(ImageAnalysisRepository.Job job, Map<String, String> corrections, boolean withMatches) {
        Map<String, Object> r = job.result();
        return new JobView(job.id(), job.status(), job.provider(), job.simulated(),
                r == null ? null : r.get("attributes"), r == null ? null : r.get("colours"), job.error(), job.createdAt(),
                withMatches ? service.matches(job, corrections) : List.of());
    }
}
