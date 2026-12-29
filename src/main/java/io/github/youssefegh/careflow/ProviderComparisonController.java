package io.github.youssefegh.careflow;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

// Expose the source-attributed comparison without adding reconciliation decisions.
@RestController
public class ProviderComparisonController {
    private final ProviderComparisonService service;

    // Reuse the comparison service for all requests.
    public ProviderComparisonController(ProviderComparisonService service) {
        this.service = service;
    }

    // Reject malformed NPIs before looking up any sources.
    @GetMapping("/api/providers/{npi}/comparison")
    public ResponseEntity<ProviderComparisonService.Result> compare(@PathVariable("npi") String npi) {
        // Avoid contacting external sources for malformed identifiers.
        if (!npi.matches("[0-9]{10}")) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(service.compare(npi));
    }
}
