package io.github.youssefegh.careflow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class ProviderService {

    private final NppesClient client;

    public ProviderService(NppesClient client) {
        this.client = client;
    }

    public List<ProviderSearchResult> search(String specialty, String city, String state) {
        NppesResponse response = client.search(specialty, city, state);
        List<ProviderSearchResult> results = new ArrayList<>();
        Map<String, Integer> positions = new LinkedHashMap<>();

        // Match primary and secondary practice locations without modifying the source records.
        for (NppesResponse.Provider provider : orEmpty(response.results())) {
            if (provider == null) {
                continue;
            }
            List<NppesResponse.Address> addresses = distinctAddresses(practiceLocations(provider)
                    .filter(address -> sameText(address.city(), city) && sameText(address.state(), state))
                    .toList());
            ProviderSearchResult result = toResult(provider, addresses);

            // Merge repeated NPIs while keeping records without an NPI separate.
            String npi = StringUtils.hasText(provider.number()) ? provider.number().trim() : null;
            Integer position = npi == null ? null : positions.get(npi);
            if (position == null) {
                if (npi != null) {
                    positions.put(npi, results.size());
                }
                results.add(result);
            }
            else {
                results.set(position, merge(results.get(position), result));
            }
        }
        return results.stream().filter(result -> !result.practiceAddresses().isEmpty()).toList();
    }

    // An NPI lookup retains every practice location, including outside the search area.
    public Optional<ProviderSearchResult> findByNpi(String npi) {
        return client.findByNpi(npi).map(provider ->
                toResult(provider, distinctAddresses(practiceLocations(provider).toList())));
    }

    // Reuse location selection for search and lookup while excluding mailing addresses.
    private static Stream<NppesResponse.Address> practiceLocations(NppesResponse.Provider provider) {
        return Stream.concat(orEmpty(provider.addresses()).stream()
                        .filter(Objects::nonNull)
                        .filter(address -> "LOCATION".equalsIgnoreCase(address.addressPurpose())),
                orEmpty(provider.practiceLocations()).stream()
                        .filter(Objects::nonNull)
                        .filter(address -> address.addressPurpose() == null
                                || "LOCATION".equalsIgnoreCase(address.addressPurpose())));
    }

    // Map the existing response shape consistently, tolerating missing profile data.
    private static ProviderSearchResult toResult(NppesResponse.Provider provider, List<NppesResponse.Address> addresses) {
        NppesResponse.Basic basic = provider.basic();
        return new ProviderSearchResult(provider.number(), basic == null ? null : basic.firstName(),
                basic == null ? null : basic.lastName(), basic == null ? null : basic.credential(),
                distinctSpecialties(orEmpty(provider.taxonomies())), addresses);
    }

    private static ProviderSearchResult merge(ProviderSearchResult first, ProviderSearchResult next) {
        return new ProviderSearchResult(first.npi(), firstPresent(first.firstName(), next.firstName()),
                firstPresent(first.lastName(), next.lastName()), firstPresent(first.credential(), next.credential()),
                distinctSpecialties(Stream.concat(first.specialties().stream(), next.specialties().stream()).toList()),
                distinctAddresses(Stream.concat(first.practiceAddresses().stream(), next.practiceAddresses().stream())
                        .toList()));
    }

    // Compare all address fields so distinct suites and phone numbers remain separate.
    private static List<NppesResponse.Address> distinctAddresses(List<NppesResponse.Address> addresses) {
        Map<NppesResponse.Address, NppesResponse.Address> unique = new LinkedHashMap<>();
        for (NppesResponse.Address address : addresses) {
            NppesResponse.Address key = new NppesResponse.Address("LOCATION",
                    normalize(address.address1()), normalize(address.address2()), normalize(address.city()),
                    normalize(address.state()), normalize(address.postalCode()), normalize(address.countryCode()),
                    normalize(address.telephoneNumber()));
            unique.putIfAbsent(key, address);
        }
        return List.copyOf(unique.values());
    }

    private static List<NppesResponse.Taxonomy> distinctSpecialties(List<NppesResponse.Taxonomy> taxonomies) {
        Map<Object, NppesResponse.Taxonomy> unique = new LinkedHashMap<>();
        for (NppesResponse.Taxonomy taxonomy : taxonomies) {
            if (taxonomy == null) {
                continue;
            }
            Object key = StringUtils.hasText(taxonomy.code()) ? normalize(taxonomy.code()) : taxonomy;
            unique.merge(key, taxonomy, (first, next) -> new NppesResponse.Taxonomy(first.code(),
                    firstPresent(first.description(), next.description()),
                    Boolean.TRUE.equals(first.primary()) || Boolean.TRUE.equals(next.primary()) ? Boolean.TRUE
                            : first.primary() != null ? first.primary() : next.primary()));
        }
        return List.copyOf(unique.values());
    }

    private static boolean sameText(String value, String expected) {
        return value != null && expected != null && value.trim().equalsIgnoreCase(expected.trim());
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private static String firstPresent(String first, String next) {
        return StringUtils.hasText(first) ? first : next;
    }

    private static <T> List<T> orEmpty(List<T> values) {
        return values == null ? List.of() : values;
    }
}
