package io.github.youssefegh.careflow;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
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

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ProviderSearchResult>> search(
            @RequestParam("specialty") String specialty,
            @RequestParam("city") String city,
            @RequestParam("state") String state) {
        if (!StringUtils.hasText(specialty) || !StringUtils.hasText(city) || !StringUtils.hasText(state)
                || !state.trim().matches("[A-Za-z]{2}")) {
            return ResponseEntity.badRequest().build();
        }

        // NppesClient reports upstream failures as IllegalStateException.
        try {
            return ResponseEntity.ok(providerService.search(specialty.trim(), city.trim(), state.trim()));
        }
        catch (IllegalStateException ex) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }
}
