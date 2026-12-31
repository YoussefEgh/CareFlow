package io.github.youssefegh.careflow;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

// Expose a read-only profile assembled for the requested provider.
@RestController
public class UnifiedProviderController {
    private final UnifiedProviderService service;

    // Delegate consolidation to the same service used outside HTTP requests.
    public UnifiedProviderController(UnifiedProviderService service) {
        this.service = service;
    }

    // Return source statuses even when no real record is available.
    @GetMapping("/api/providers/{npi}/profile")
    public ResponseEntity<UnifiedProviderProfile> profile(@PathVariable("npi") String npi) {
        // Reject malformed identifiers before requesting a comparison.
        if (!npi.matches("[0-9]{10}")) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(service.profile(npi));
    }
}
