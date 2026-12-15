package ai.fashionaist.stylist;

import ai.fashionaist.design.Design;
import ai.fashionaist.design.DesignService;
import ai.fashionaist.design.DesignSpec;
import ai.fashionaist.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class StylistController {

    private final StylistService stylist;
    private final DesignService designs;

    public StylistController(StylistService stylist, DesignService designs) {
        this.stylist = stylist;
        this.designs = designs;
    }

    public record ReviewOptions(@DecimalMin("1") BigDecimal budget) {
    }

    @PostMapping("/designs/{id}/stylist-review")
    public StylistService.Review reviewSaved(@PathVariable UUID id, @RequestBody(required = false) @Valid ReviewOptions options,
                                             @AuthenticationPrincipal Jwt jwt) {
        Design d = designs.get(CurrentUser.of(jwt).id(), id);
        return stylist.review(d.spec(), d.tags(), options == null ? null : options.budget());
    }

    public record DraftReview(@NotNull @Valid DesignSpec spec, List<String> tags, @DecimalMin("1") BigDecimal budget) {
    }

    /** Review the Playground's unsaved state. */
    @PostMapping("/stylist/review")
    public StylistService.Review reviewDraft(@Valid @RequestBody DraftReview body) {
        return stylist.review(body.spec(), body.tags(), body.budget());
    }
}
