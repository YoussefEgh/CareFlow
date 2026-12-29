package io.github.youssefegh.careflow;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SimulatedSourcesController {
    private final SimulatedSourcesService service;

    public SimulatedSourcesController(SimulatedSourcesService service) {
        this.service = service;
    }

    // Reject malformed identifiers and return separate source lists, including empty lists.
    @GetMapping("/api/providers/{npi}/simulated-sources")
    public ResponseEntity<SimulatedSourcesService.Sources> findByNpi(@PathVariable("npi") String npi) {
        if (!npi.matches("[0-9]{10}")) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(service.findByNpi(npi));
    }
}
