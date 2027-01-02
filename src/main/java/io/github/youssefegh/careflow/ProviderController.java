package io.github.youssefegh.careflow;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/providers")
public class ProviderController {

    private final ProviderService providerService;

    public ProviderController(ProviderService providerService) {
        this.providerService = providerService;
    }

    // Validate the NPI before contacting NPPES and map absence separately from upstream failure.
    @GetMapping(value = "/{npi}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProviderSearchResult> findByNpi(@PathVariable("npi") String npi) {
        if (!npi.matches("[0-9]{10}")) {
            return ResponseEntity.badRequest().build();
        }
        try {
            return providerService.findByNpi(npi).map(ResponseEntity::ok)
                    .orElseGet(() -> ResponseEntity.notFound().build());
        }
        // Reserve gateway errors for failures reported by the registry client.
        catch (NppesClient.RegistryFailure ex) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ProviderSearchResult>> search(
            @RequestParam("specialty") String specialty,
            @RequestParam("city") String city,
            @RequestParam("state") String state) {
        if (!StringUtils.hasText(specialty) || !StringUtils.hasText(city) || !StringUtils.hasText(state)
                || !state.trim().matches("[A-Za-z]{2}")) {
            return ResponseEntity.badRequest().build();
        }

        // Publish the upstream limit without changing the existing JSON list.
        try {
            return ResponseEntity.ok().header("X-NPPES-Search-Limit", String.valueOf(NppesClient.SEARCH_LIMIT))
                    .body(providerService.search(specialty.trim(), city.trim(), state.trim()));
        }
        // Keep registry errors distinct from local processing defects.
        catch (NppesClient.RegistryFailure ex) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }
}
