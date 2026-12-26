package io.github.youssefegh.careflow;

import java.util.List;

public record ProviderSearchResult(
        String npi,
        String firstName,
        String lastName,
        String credential,
        List<NppesResponse.Taxonomy> specialties,
        List<NppesResponse.Address> practiceAddresses) {
}
