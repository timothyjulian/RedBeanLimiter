package io.github.timothyjulian.redbeanlimiter.example;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import io.github.timothyjulian.redbeanlimiter.DynamicRateLimit;
import io.github.timothyjulian.redbeanlimiter.RateLimit;
import io.github.timothyjulian.redbeanlimiter.RateLimitExceededException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class CatalogController {

    @GetMapping("/catalog/featured")
    @RateLimit(value = "featured", permits = 2, window = "10s")
    public List<String> featured() {
        return List.of("Juniper lamp");
    }

    @GetMapping("/catalog")
    @DynamicRateLimit(sourceContext = "catalog", source = CatalogRateLimitSourceData.class)
    public List<String> catalog(@RequestHeader("X-Demo-Reader") String reader) {
        return List.of("Juniper lamp", "Fern bookshelf");
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<Map<String, String>> rateLimited(RateLimitExceededException error) {
        Duration retry = error.getRetryAfter();
        long seconds = retry.toSeconds() + (retry.toMillisPart() > 0 ? 1 : 0);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(seconds))
                .body(Map.of("error", "Rate limit exceeded", "policy", error.getPolicy()));
    }
}
