package ai.fashionaist.assistant;

import ai.fashionaist.shared.AiClient;
import ai.fashionaist.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantController {

    private final AssistantService assistant;
    private final KnowledgeRepository knowledge;

    public AssistantController(AssistantService assistant, KnowledgeRepository knowledge) {
        this.assistant = assistant;
        this.knowledge = knowledge;
    }

    public record Ask(@NotBlank @Size(max = 500) String question, UUID designId, @Size(max = 20) List<AiClient.Turn> history) {
    }

    @PostMapping("/ask")
    public AssistantService.Reply ask(@Valid @RequestBody Ask body, @AuthenticationPrincipal Jwt jwt) {
        return assistant.ask(CurrentUser.of(jwt).id(), body.question().trim(), body.designId(), body.history());
    }

    /** How much of the knowledge base is indexed; useful while the indexer catches up. */
    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of("knowledgeChunks", knowledge.count(), "sources", EmbeddingIndexer.loadChunks().size());
    }
}
