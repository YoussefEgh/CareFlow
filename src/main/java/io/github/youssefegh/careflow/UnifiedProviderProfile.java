package io.github.youssefegh.careflow;

import java.util.List;
import java.util.Map;

import io.github.youssefegh.careflow.ProviderComparisonService.*;

// Keep demonstration findings outside the consolidated real provider fields.
public record UnifiedProviderProfile(String npi, Map<String, String> sourceStatus, Value name, Value credential,
        List<Value> specialties, List<Practice> locations, Group demonstration) {

    // A null selection leaves missing or disputed observations available for review.
    public record Value(String selected, Classification classification, boolean uncorroborated,
            List<Evidence> evidence) {}

    // Preserve structured source addresses and the phone observations belonging to this site.
    public record Practice(Value address, Value phone, List<Location> observations) {}
}
