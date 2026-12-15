package ai.fashionaist.gamification;

import ai.fashionaist.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/gamification")
public class GamificationController {

    private final GamificationService service;

    public GamificationController(GamificationService service) {
        this.service = service;
    }

    @GetMapping("/profile")
    public GamificationService.Profile profile(@AuthenticationPrincipal Jwt jwt) {
        return service.profile(CurrentUser.of(jwt).id());
    }

    public record CompleteRequest(@NotNull UUID designId) {
    }

    /** Takes a designId, not "I'm done": the server verifies the rule. Idempotent. */
    @PostMapping("/challenges/{id}/complete")
    public GamificationService.Completion complete(@PathVariable String id, @Valid @RequestBody CompleteRequest body,
                                                   @AuthenticationPrincipal Jwt jwt) {
        return service.complete(CurrentUser.of(jwt).id(), id, body.designId());
    }
}
