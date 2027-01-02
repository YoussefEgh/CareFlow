package io.github.youssefegh.careflow;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Exercise comparison decisions without calling external sources.
class ProviderComparisonServiceTest {
    private final NppesClient nppes = mock(NppesClient.class);
    private final MedicareProviderRepository medicare = mock(MedicareProviderRepository.class);
    private final SimulatedSourcesService simulated = mock(SimulatedSourcesService.class);
    private final ProviderComparisonService service = new ProviderComparisonService(nppes, medicare, simulated);
    private static final String NPI = "1952557316";

    // Exercise exact, formatted, missing, additional and conflicting evidence.
    @Test
    void classifiesEvidenceAndLocationPhones() throws Exception {
        // Model two suites at one building and a separate practice.
        var address = new NppesResponse.Address("LOCATION", "100 MAIN ST", "STE 2", "CHICAGO", "IL",
                "60601", "US", "312-555-0100");
        var extra = new NppesResponse.Address("LOCATION", "200 OTHER ST", null, "CHICAGO", "IL",
                "60601", "US", "312-555-0102");
        var suite = new NppesResponse.Address("LOCATION", "100 MAIN ST", "STE 3", "CHICAGO", "IL",
                "60601", "US", "312-555-0103");
        var provider = new NppesResponse.Provider(NPI, "NPI-1", new NppesResponse.Basic("JANE", "DOE", "MD", "A"),
                List.of(address, extra, suite), List.of(), List.of(new NppesResponse.Taxonomy("x", "Cardiology", true),
                new NppesResponse.Taxonomy("y", "Internal Medicine", false)));
        // Provide a single corresponding Medicare site with a different phone.
        when(nppes.findByNpi(NPI)).thenReturn(Optional.of(provider));
        when(medicare.findByNpi(NPI)).thenReturn(List.of(row("JANE", "DOE", null, "CARDIOVASCULAR DISEASE",
                "100 MAIN STREET", "STE 2", "312-555-0199", "")));
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(), List.of(), List.of()));
        var result = service.compare(NPI);
        var fields = result.real().fields();
        // Check identity and specialty classifications independently of locations.
        assertTrue(fields.stream().anyMatch(f -> f.classification() == ProviderComparisonService.Classification.EXACT));
        assertTrue(fields.stream().anyMatch(f -> f.classification() == ProviderComparisonService.Classification.FORMAT_EQUIVALENT));
        assertTrue(fields.stream().anyMatch(f -> f.classification() == ProviderComparisonService.Classification.ADDITIONAL));
        assertTrue(fields.stream().anyMatch(f -> f.classification() == ProviderComparisonService.Classification.MISSING));
        // Restrict phone comparisons to the matching suite.
        assertTrue(result.real().locations().stream().anyMatch(l -> l.phone() != null
                && l.phone().classification() == ProviderComparisonService.Classification.CONFLICTING));
        assertTrue(result.real().locations().stream().anyMatch(l -> l.classification()
                == ProviderComparisonService.Classification.ADDITIONAL));
        assertTrue(result.real().locations().stream().anyMatch(l -> l.addresses().stream()
                .anyMatch(e -> e.normalized() != null && e.source().equals("MEDICARE"))));
        assertTrue(result.real().locations().stream().anyMatch(l -> l.evidence().size() == 1
                && "STE 3".equals(l.evidence().getFirst().address2()) && l.phone() == null));
        // Verify the comparison route exposes the requested provider.
        MockMvcBuilders.standaloneSetup(new ProviderComparisonController(service)).build()
                .perform(get("/api/providers/1952557316/comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.npi").value(NPI)).andExpect(jsonPath("$.real.label").exists());
    }

    // Preserve uncertain suites and keep synthetic conflicts out of real findings.
    @Test
    void separatesSimulationAndMarksAmbiguousLocations() {
        // Model a suppressed suite and an abbreviated first name.
        var address = new NppesResponse.Address("LOCATION", "100 MAIN ST", "STE 2", "CHICAGO", "IL",
                "60601", "US", "312-555-0100");
        when(nppes.findByNpi(NPI)).thenReturn(Optional.of(new NppesResponse.Provider(NPI, "NPI-1",
                new NppesResponse.Basic("JANE", "DOE", "MD", "A"), List.of(address), List.of(), List.of())));
        when(medicare.findByNpi(NPI)).thenReturn(List.of(row("J", "DOE", "MD", null,
                "100 MAIN ST", null, "312-555-0199", "Y")));
        // Introduce unrelated synthetic evidence to test isolation.
        var ehr = new SimulatedSourcesService.EhrRecord("x", NPI, true, "NOT THE REAL PROVIDER",
                List.of("Dermatology"), List.of(), "Demo");
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(ehr), List.of(), List.of()));
        var result = service.compare(NPI);
        // Keep uncertain matches unresolved and exclude synthetic evidence.
        assertTrue(result.real().fields().stream().anyMatch(f -> f.classification()
                == ProviderComparisonService.Classification.AMBIGUOUS));
        assertTrue(result.real().locations().stream().anyMatch(l -> l.classification()
                == ProviderComparisonService.Classification.AMBIGUOUS && l.phone() == null));
        assertTrue(result.real().fields().stream().flatMap(f -> f.evidence().stream()).noneMatch(e -> e.simulated()));
        assertEquals("NOT THE REAL PROVIDER", result.simulatedSources().ehr().getFirst().providerName());
    }

    // Keep unavailable sources distinct from records that are not present.
    @Test
    void reportsSourceFailuresWithoutInventingConflicts() {
        // Simulate a registry outage alongside an empty Medicare response.
        when(nppes.findByNpi(NPI)).thenThrow(new NppesClient.RegistryFailure("offline", null));
        when(medicare.findByNpi(NPI)).thenReturn(List.of());
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(), List.of(), List.of()));
        var result = service.compare(NPI);
        // Verify that unavailable evidence cannot produce a conflict.
        assertEquals("UNAVAILABLE", result.sourceStatus().get("NPPES"));
        assertEquals("MISSING", result.sourceStatus().get("MEDICARE"));
        assertTrue(result.real().fields().isEmpty());
    }

    // An unavailable database should not prevent independent source reads.
    @Test
    void distinguishesDatabaseOutagesFromDefects() {
        when(medicare.findByNpi(NPI)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("offline"))
                .thenThrow(new IllegalStateException("unexpected state"));
        when(simulated.findByNpi(NPI)).thenThrow(new org.springframework.dao.QueryTimeoutException("timeout"));
        var result = service.compare(NPI);
        assertEquals("UNAVAILABLE", result.sourceStatus().get("MEDICARE"));
        assertEquals("UNAVAILABLE", result.sourceStatus().get("SIMULATED_EHR"));
        assertEquals("MISSING", result.sourceStatus().get("NPPES"));
        // Local defects must propagate instead of appearing as source outages.
        assertThrows(IllegalStateException.class, () -> service.compare(NPI));
        when(nppes.findByNpi(NPI)).thenThrow(new NullPointerException("unexpected null"));
        assertThrows(NullPointerException.class, () -> service.compare(NPI));
    }

    // Multiple affiliations at one contact must not prevent a confirmed phone comparison.
    @Test
    void comparesDuplicateEnrollmentsWithoutLosingEvidence() {
        var site = new NppesResponse.Address("LOCATION", "12 MAIN ST", "STE 2", "CHICAGO", "IL",
                "60601", "US", "3125550100");
        when(nppes.findByNpi(NPI)).thenReturn(Optional.of(new NppesResponse.Provider(NPI, "NPI-1",
                null, List.of(site), List.of(), List.of())));
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(), List.of(), List.of()));
        // Keep identical contacts, formatting variants and an independent suite in the raw rows.
        var rows = List.of(enrollment("A", "STE 2", "3125550100"), enrollment("B", "STE 2", "3125550100"),
                enrollment("C", "SUITE 2", "312-555-0100"), enrollment("D", "STE 3", "3125550101"));
        when(medicare.findByNpi(NPI)).thenReturn(rows);
        var result = service.compare(NPI);
        assertEquals(rows, result.medicare());
        assertEquals(2, result.real().locations().size());
        var matched = result.real().locations().getFirst();
        assertEquals(ProviderComparisonService.Classification.FORMAT_EQUIVALENT, matched.phone().classification());
        assertEquals(3, matched.phone().evidence().size());
        assertEquals("STE 3", result.real().locations().getLast().evidence().getFirst().address2());

        // Distinct phones at the same suite remain separate evidence requiring review.
        when(medicare.findByNpi(NPI)).thenReturn(List.of(rows.getFirst(), enrollment("E", "STE 2", "3125550199")));
        var competing = service.compare(NPI).real().locations();
        assertEquals(3, competing.size());
        assertTrue(competing.stream().allMatch(l -> l.phone() == null
                && l.classification() == ProviderComparisonService.Classification.AMBIGUOUS));
    }

    // Model separate affiliations sharing the same building.
    private static MedicareProviderRow enrollment(String organization, String suite, String phone) {
        return new MedicareProviderRow(NPI, null, organization, "Jane", "Doe", null, null, null, null,
                null, null, null, null, null, organization, null, null, "12 MAIN ST", suite, null,
                "CHICAGO", "IL", "60601", phone, null);
    }

    // A single conflicting name must not also be reported as additional information.
    @Test
    void reportsSingleValueConflictOnlyOnce() {
        // Supply one distinct full name per real source.
        when(nppes.findByNpi(NPI)).thenReturn(Optional.of(new NppesResponse.Provider(NPI, "NPI-1",
                new NppesResponse.Basic("JANE", "DOE", null, "A"), List.of(), List.of(), List.of())));
        when(medicare.findByNpi(NPI)).thenReturn(List.of(row("JOHN", "SMITH", null, null,
                null, null, null, null)));
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(), List.of(), List.of()));

        // Compare the two source names and verify the conflict is the only name finding.
        var names = service.compare(NPI).real().fields().stream().filter(f -> f.field().equals("name")).toList();
        assertEquals(1, names.size());
        assertEquals(ProviderComparisonService.Classification.CONFLICTING, names.getFirst().classification());
    }

    // Verify all four directions without changing the reported street or hiding a phone conflict.
    @Test
    void matchesSupportedDirections() {
        // Exercise prefixes with a shared postal code and an explicit street name.
        for (String direction : List.of("NORTH", "SOUTH", "EAST", "WEST")) {
            String original = "12 " + direction + " MAIN ST";
            var sites = compareStreets(original, "12 " + direction.charAt(0) + " MAIN ST", "60601", "STE 2");
            assertEquals(1, sites.size());
            assertEquals(ProviderComparisonService.Classification.FORMAT_EQUIVALENT, sites.getFirst().classification());
            assertEquals(original, sites.getFirst().evidence().getFirst().address1());
            assertEquals(ProviderComparisonService.Classification.CONFLICTING, sites.getFirst().phone().classification());
        }
        // A suffix after a street type can also represent a direction.
        assertEquals(1, compareStreets("12 MAIN ST WEST", "12 MAIN ST W", "60601", "STE 2").size());
        // A matching ZIP+4 supports a direction that could also be the street name.
        var shortStreet = compareStreets("12 WEST AVE", "12 W AVE", "60601-1234", "STE 2");
        assertEquals(1, shortStreet.size());
        assertEquals(ProviderComparisonService.Classification.FORMAT_EQUIVALENT, shortStreet.getFirst().classification());
    }

    // A direction used as the whole street name needs stronger evidence than a shared ZIP.
    @Test
    void leavesWeakDirectionalMatchesUnresolved() {
        var sites = compareStreets("12 NORTH AVE", "12 N AVE", "60601", "STE 2");
        assertEquals(2, sites.size());
        assertTrue(sites.stream().allMatch(site -> site.phone() == null
                && site.classification() == ProviderComparisonService.Classification.AMBIGUOUS));
    }

    // Distinct directions, embedded street words and separate suites must remain independent.
    @Test
    void preservesDistinctLocations() {
        assertEquals(2, compareStreets("12 EAST MAIN ST", "12 W MAIN ST", "60601", "STE 2").size());
        assertEquals(2, compareStreets("12 OLD NORTH ST", "12 OLD N ST", "60601", "STE 2").size());
        assertEquals(2, compareStreets("12 SOUTH MAIN ST", "12 S MAIN ST", "60601", "STE 3").size());
    }

    // Compare suites across lines and keep the source spelling available for investigation.
    @Test
    void normalizesEquivalentSuiteDesignations() {
        // The same suite can appear inline or on a separate address line.
        for (String unit : List.of("SUITE 020A", "STE. 020A", "#020A", "# 020A")) {
            var sites = compareUnits("12 MAIN STREET " + unit, null, "12 MAIN ST", "STE 020A", "60601", "60601");
            assertEquals(1, sites.size());
            var site = sites.getFirst();
            assertEquals(ProviderComparisonService.Classification.FORMAT_EQUIVALENT, site.classification());
            assertEquals(site.addresses().getFirst().normalized(), site.addresses().getLast().normalized());
            assertEquals("12 MAIN STREET " + unit, site.evidence().getFirst().address1());
            assertEquals(ProviderComparisonService.Classification.CONFLICTING, site.phone().classification());
        }
    }

    // Pair inline suite aliases without relying on matching phones or postal codes.
    @Test
    void matchesInlineSuitesWithoutPostalData() {
        var sites = compareUnits("42 Spring Blvd Ste 200", null, "42 SPRING BOULEVARD #200", null, null, null);
        assertEquals(1, sites.size());
        assertEquals(ProviderComparisonService.Classification.FORMAT_EQUIVALENT, sites.getFirst().classification());
        assertEquals(ProviderComparisonService.Classification.CONFLICTING, sites.getFirst().phone().classification());
    }

    // Distinct unit types and identifiers cannot corroborate one another.
    @Test
    void keepsApartmentsBuildingsAndOtherSuitesSeparate() {
        // Include a leading zero to guard against numeric coercion.
        for (String unit : List.of("APT 2", "BUILDING 2", "STE 02", "#3", "APT #2")) {
            var sites = compareStreets("12 MAIN ST", "12 MAIN ST", "60601", unit);
            assertEquals(2, sites.size());
            assertTrue(sites.stream().allMatch(site -> site.phone() == null
                    && site.classification() == ProviderComparisonService.Classification.ADDITIONAL));
        }
    }

    // Missing units and insufficient postal support leave both sides unresolved.
    @Test
    void requiresUnitAndPostalSupport() {
        var missing = compareUnits("12 MAIN ST #2", null, "12 MAIN ST", null, "60601", "60601");
        var postal = compareUnits("12 MAIN ST #2", null, "12 MAIN ST", "SUITE 2", "60601", "60602");
        var directional = compareUnits("12 NORTH AVE #2", null, "12 N AVE", "STE 2", "60601", "60601");
        // Uncertain pairs must never generate a phone comparison.
        for (var sites : List.of(missing, postal, directional)) {
            assertEquals(2, sites.size());
            assertTrue(sites.stream().allMatch(site -> site.phone() == null
                    && site.classification() == ProviderComparisonService.Classification.AMBIGUOUS));
        }
    }

    // Hold the city and state constant while varying the street and suite evidence.
    private List<ProviderComparisonService.LocationFinding> compareStreets(String first, String second,
            String zip, String suite) {
        return compareUnits(first, "STE 2", second, suite, zip, zip.replace("-", ""));
    }

    // Exercise the real comparison with separately controlled source address components.
    private List<ProviderComparisonService.LocationFinding> compareUnits(String first, String firstUnit,
            String second, String suite, String zip, String secondZip) {
        var location = new NppesResponse.Address("LOCATION", first, firstUnit, "CHICAGO", "IL", zip, "US", "3125550100");
        when(nppes.findByNpi(NPI)).thenReturn(Optional.of(new NppesResponse.Provider(
                NPI, "NPI-1", null, List.of(location), List.of(), List.of())));
        // Use the compact postal format provided by Medicare.
        when(medicare.findByNpi(NPI)).thenReturn(List.of(new MedicareProviderRow(NPI, null, null, "JANE", "DOE",
                null, null, null, null, null, null, null, null, null, null, null, null, second, suite, "",
                "CHICAGO", "IL", secondZip, "3125550199", null)));
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(), List.of(), List.of()));
        return service.compare(NPI).real().locations();
    }

    // Supply a minimal Medicare row while retaining the address suppression marker.
    private static MedicareProviderRow row(String first, String last, String credential, String specialty,
            String address, String suite, String phone, String suppressed) {
        return new MedicareProviderRow(NPI, null, null, first, last, null, null, credential, specialty,
                null, null, null, null, null, null, null, null, address, suite, suppressed,
                "CHICAGO", "IL", "60601", phone, null);
    }
}
