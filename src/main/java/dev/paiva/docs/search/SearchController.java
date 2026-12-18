package dev.paiva.docs.search;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/v1/search")
class SearchController {

    record SearchResponse(String query, List<SearchService.Hit> items) {
    }

    private final SearchService search;
    private final SearchRateLimiter limiter;

    SearchController(SearchService search, SearchRateLimiter limiter) {
        this.search = search;
        this.limiter = limiter;
    }

    @GetMapping
    SearchResponse search(@AuthenticationPrincipal Jwt jwt,
            @RequestParam @NotBlank @Size(max = 300) String q,
            @RequestParam(defaultValue = "10") @Min(1) @Max(20) int limit) {
        UUID user = UUID.fromString(jwt.getSubject());
        limiter.check(user);
        String query = q.strip();
        return new SearchResponse(query, search.search(user, query, limit));
    }
}
