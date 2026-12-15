package ai.fashionaist.shared;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Async image analysis, scheduled embedding indexing, and consistent problem responses. */
@Configuration
@EnableAsync
@EnableScheduling
public class PlatformConfig {

    @RestControllerAdvice
    static class Errors {

        @ExceptionHandler(AiClient.AiUnavailableException.class)
        ProblemDetail aiUnavailable(AiClient.AiUnavailableException e) {
            ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                    "The AI service is not reachable right now. Try again shortly.");
            p.setTitle("AI_UNAVAILABLE");
            return p;
        }
    }
}
