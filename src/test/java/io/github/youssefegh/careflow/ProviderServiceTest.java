package io.github.youssefegh.careflow;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProviderServiceTest {

    private final NppesClient client = mock(NppesClient.class);
    private final ProviderService service = new ProviderService(client);

    @Test
    void filtersMailingAndNonmatchingLocationsAndAcceptsSecondaryLocations() {
        var matching = address(null, "  schaumburg ", " il ", "Suite 2", "123");
        var provider = provider("1", null, List.of(address("LOCATION", "Oak Park", "IL", null, "123"),
                address("MAILING", "Schaumburg", "IL", null, "123")), List.of(matching), null);
        var excluded = provider("2", null, List.of(address("LOCATION", "Schaumburg", "WI", null, "123")),
                null, null);
        respond(provider, excluded);

        var results = search();

        assertEquals(1, results.size());
        assertEquals("1", results.get(0).npi());
        assertEquals(List.of(matching), results.get(0).practiceAddresses());
        verify(client).search("Cardiovascular Disease", "Schaumburg", "IL");
    }

    @Test
    void mergesDuplicateNpisWithDifferentLocationsAndComplementaryInformation() {
        var suite1 = address("LOCATION", "Schaumburg", "IL", "Suite 1", "123");
        var suite2 = address("LOCATION", "Schaumburg", "IL", "Suite 2", "123");
        var first = provider("123", new NppesResponse.Basic("Alex", null, null, null), List.of(suite1), null,
                List.of(new NppesResponse.Taxonomy("A", "Cardiology", false)));
        var second = provider("123", new NppesResponse.Basic(null, "Jones", "MD", null),
                List.of(address("LOCATION", "Oak Park", "IL", null, "123")), List.of(suite2),
                List.of(new NppesResponse.Taxonomy("B", "Internal Medicine", true)));
        respond(first, second);

        var results = search();

        assertEquals(1, results.size());
        var result = results.get(0);
        assertEquals("Alex", result.firstName());
        assertEquals("Jones", result.lastName());
        assertEquals("MD", result.credential());
        assertEquals(List.of(suite1, suite2), result.practiceAddresses());
        assertEquals(List.of("A", "B"), result.specialties().stream().map(NppesResponse.Taxonomy::code).toList());
        assertNull(first.basic().lastName());
        assertEquals(List.of(suite2), second.practiceLocations());
    }

    @Test
    void mergesComplementaryDataFromDuplicateWithoutMatchingLocation() {
        var first = provider("123", new NppesResponse.Basic("Alex", null, null, null),
                List.of(address("LOCATION", "Oak Park", "IL", null, "123")), null,
                List.of(new NppesResponse.Taxonomy("A", "Cardiology", false)));
        var second = provider("123", new NppesResponse.Basic(null, "Jones", "MD", null),
                List.of(address("LOCATION", "Schaumburg", "IL", null, "123")), null, null);
        respond(first, second);

        var result = search().get(0);

        assertEquals("Alex", result.firstName());
        assertEquals("Jones", result.lastName());
        assertEquals(List.of("A"), result.specialties().stream().map(NppesResponse.Taxonomy::code).toList());
        assertEquals(1, result.practiceAddresses().size());
    }

    @Test
    void mergesComplementaryDataWhenMatchingRecordComesFirst() {
        var matchingAddress = address("LOCATION", "Schaumburg", "IL", "Suite 9", "123");
        var matching = provider("123", new NppesResponse.Basic(null, "Jones", "MD", null),
                List.of(matchingAddress), null, null);
        var elsewhere = provider("123", new NppesResponse.Basic("Alex", null, null, null),
                List.of(address("LOCATION", "Oak Park", "IL", "Suite 2", "456")), null,
                List.of(new NppesResponse.Taxonomy("A", "Cardiology", false)));
        respond(matching, elsewhere);

        var results = search();

        assertEquals(1, results.size());
        assertEquals("Alex", results.get(0).firstName());
        assertEquals("Jones", results.get(0).lastName());
        assertEquals(List.of("A"), results.get(0).specialties().stream()
                .map(NppesResponse.Taxonomy::code).toList());
        assertEquals(List.of(matchingAddress), results.get(0).practiceAddresses());
    }

    @Test
    void retainsDistinctSuitesAndPhonesWhileDeduplicatingIdenticalAddresses() {
        var first = address("LOCATION", "Schaumburg", "IL", "Suite 1", "123");
        var equivalent = address(null, " schaumburg ", "il", " suite 1 ", "123");
        var otherSuite = address("LOCATION", "Schaumburg", "IL", "Suite 2", "123");
        var otherPhone = address("LOCATION", "Schaumburg", "IL", "Suite 1", "456");
        respond(provider("1", null, List.of(first), List.of(equivalent, otherSuite, otherPhone), null));

        assertEquals(List.of(first, otherSuite, otherPhone), search().get(0).practiceAddresses());
    }

    @Test
    void deduplicatesSpecialtyCodesAndPreservesPrimaryStatus() {
        respond(provider("1", null, List.of(address("LOCATION", "Schaumburg", "IL", null, null)), null,
                Arrays.asList(new NppesResponse.Taxonomy("A", null, false), null,
                        new NppesResponse.Taxonomy(" a ", "Cardiology", true),
                        new NppesResponse.Taxonomy("B", "Internal Medicine", false))));

        assertEquals(List.of(new NppesResponse.Taxonomy("A", "Cardiology", true),
                new NppesResponse.Taxonomy("B", "Internal Medicine", false)), search().get(0).specialties());
    }

    @Test
    void handlesMissingFieldsAndKeepsMissingNpisSeparate() {
        var matching = address(null, "Schaumburg", "IL", null, null);
        var missing = provider(null, null, null, Arrays.asList(null, matching), null);
        respond(missing, missing, provider("3", null, null, null, null), null);

        var results = search();

        assertEquals(2, results.size());
        assertNull(results.get(0).npi());
        assertNull(results.get(0).firstName());
        assertNull(results.get(0).credential());
        assertTrue(results.get(0).specialties().isEmpty());
        assertEquals(List.of(matching), results.get(0).practiceAddresses());
    }

    @Test
    void returnsEmptyForMissingOrEmptyResults() {
        when(client.search(anyString(), anyString(), anyString()))
                .thenReturn(new NppesResponse(0, null), new NppesResponse(0, List.of()));

        assertTrue(search().isEmpty());
        assertTrue(search().isEmpty());
    }

    @Test
    void propagatesClientFailures() {
        var failure = new IllegalStateException("NPPES unavailable");
        when(client.search(anyString(), anyString(), anyString())).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class, this::search));
    }

    private List<ProviderSearchResult> search() {
        return service.search("Cardiovascular Disease", "Schaumburg", "IL");
    }

    private void respond(NppesResponse.Provider... providers) {
        when(client.search(anyString(), anyString(), anyString()))
                .thenReturn(new NppesResponse(providers.length, Arrays.asList(providers)));
    }

    private static NppesResponse.Provider provider(String npi, NppesResponse.Basic basic,
            List<NppesResponse.Address> addresses, List<NppesResponse.Address> secondary,
            List<NppesResponse.Taxonomy> specialties) {
        return new NppesResponse.Provider(npi, "NPI-1", basic, addresses, secondary, specialties);
    }

    private static NppesResponse.Address address(String purpose, String city, String state, String suite,
            String phone) {
        return new NppesResponse.Address(purpose, "123 Main St", suite, city, state, "60173", "US", phone);
    }
}
