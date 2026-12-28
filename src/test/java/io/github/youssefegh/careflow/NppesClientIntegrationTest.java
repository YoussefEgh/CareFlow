package io.github.youssefegh.careflow;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "careflow.nppesIntegration", matches = "true")
class NppesClientIntegrationTest {

    @Test
    void findsIndividualByNpi() {
        NppesResponse.Provider provider = new NppesClient(RestClient.builder())
                .findByNpi("1952557316")
                .orElseThrow(() -> new AssertionError("Expected an individual provider"));

        assertEquals("1952557316", provider.number());
        assertEquals("NPI-1", provider.enumerationType());
        List<NppesResponse.Address> primary = provider.addresses() == null ? List.of() : provider.addresses().stream()
                .filter(Objects::nonNull)
                .filter(address -> "LOCATION".equalsIgnoreCase(address.addressPurpose()))
                .toList();
        List<NppesResponse.Address> secondary = provider.practiceLocations() == null
                ? List.of() : provider.practiceLocations();
        System.out.println("Primary practice locations: " + primary);
        System.out.println("Secondary practice locations: " + secondary);
    }

    @Test
    void searchesLiveNppes() {
        NppesResponse response = new NppesClient(RestClient.builder())
                .search("Cardiovascular Disease", "Schaumburg", "IL");

        assertNotNull(response);
        assertNotNull(response.resultCount());
        assertNotNull(response.results());
        assertEquals(response.resultCount().intValue(), response.results().size());
        assertTrue(response.resultCount() > 0, "Expected providers for the live search");
        System.out.println("NPPES results returned: " + response.resultCount());

        int displayed = 0;
        for (NppesResponse.Provider provider : response.results()) {
            assertNotNull(provider.number());
            assertEquals("NPI-1", provider.enumerationType());
            List<NppesResponse.Address> matchingAddresses = Stream.of(provider.addresses(), provider.practiceLocations())
                    .filter(Objects::nonNull)
                    .flatMap(List::stream)
                    .filter(Objects::nonNull)
                    .filter(address -> "LOCATION".equalsIgnoreCase(address.addressPurpose()))
                    .filter(address -> "Schaumburg".equalsIgnoreCase(address.city())
                            && "IL".equalsIgnoreCase(address.state()))
                    .toList();
            assertTrue(!matchingAddresses.isEmpty(), "No matching practice location for NPI " + provider.number());
            if (displayed++ >= 3) {
                continue;
            }
            NppesResponse.Basic basic = provider.basic();
            String name = basic == null ? "Unavailable" : String.join(" ",
                    Objects.toString(basic.firstName(), ""), Objects.toString(basic.lastName(), "")).trim();
            List<String> specialties = provider.taxonomies() == null ? List.of() : provider.taxonomies().stream()
                    .map(NppesResponse.Taxonomy::description).filter(Objects::nonNull).distinct().toList();
            List<String> addresses = matchingAddresses.stream()
                    .map(address -> String.join(", ", Stream.of(address.address1(), address.address2(),
                            address.city(), address.state(), address.postalCode())
                            .filter(value -> value != null && !value.isBlank()).toList()))
                    .toList();
            System.out.printf("Name: %s | NPI: %s%nSpecialties: %s%nPractice addresses: %s%n",
                    name, provider.number(), specialties, addresses);
        }
    }
}
