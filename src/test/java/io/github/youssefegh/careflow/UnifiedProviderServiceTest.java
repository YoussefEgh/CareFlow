package io.github.youssefegh.careflow;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static io.github.youssefegh.careflow.ProviderComparisonService.Classification.*;

// Exercise real comparison rules with isolated source lookups.
class UnifiedProviderServiceTest {
    private static final String NPI = "1952557316";
    private final NppesClient registry = mock(NppesClient.class);
    private final MedicareProviderRepository medicare = mock(MedicareProviderRepository.class);
    private final SimulatedSourcesService simulated = mock(SimulatedSourcesService.class);
    private final UnifiedProviderService service = new UnifiedProviderService(
            new ProviderComparisonService(registry, medicare, simulated));

    // Provide two suites and two specialties so one-sided information cannot disappear.
    private void registryFixture() {
        var practices = List.of(site("STE 1", "312-555-0100"), site("STE 2", "312-555-0101"));
        var specialties = List.of(new NppesResponse.Taxonomy("a", "Cardiology", true),
                new NppesResponse.Taxonomy("b", "Internal Medicine", false));
        when(registry.findByNpi(NPI)).thenReturn(Optional.of(new NppesResponse.Provider(NPI, "NPI-1",
                new NppesResponse.Basic("Jane", "Doe", "M.D.", "A"), practices, List.of(), specialties)));
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(), List.of(), List.of()));
    }

    // Keep each phone attached to its own suite.
    private static NppesResponse.Address site(String suite, String phone) {
        return new NppesResponse.Address("LOCATION", "12 MAIN ST", suite, "CHICAGO", "IL", "60601", "US", phone);
    }

    // Keep existing identity fixtures independent of specialty mapping cases.
    private static MedicareProviderRow row(String name, String credential) {
        return row(name, credential, "Cardiovascular Disease");
    }

    // Supply the complete Medicare label without inferring a registry code.
    private static MedicareProviderRow row(String name, String credential, String specialty) {
        return new MedicareProviderRow(NPI, null, null, name, "Doe", null, null, credential, specialty,
                null, null, null, null, null, null, null, null, "12 MAIN ST", "STE 1", null,
                "CHICAGO", "IL", "60601", "3125550199", null);
    }

    // Verify the CMS synonym and retain the separate NUCC subspecialty.
    @Test
    void groupsCardiologyWithoutMergingNuclearCardiology() {
        var cardio = new NppesResponse.Taxonomy("207RC0000X", "Internal Medicine, Cardiovascular Disease", true);
        var nuclear = new NppesResponse.Taxonomy("207UN0901X", "Nuclear Medicine, Nuclear Cardiology", false);
        var values = specialtyProfile("CARDIOVASCULAR DISEASE (CARDIOLOGY)", nuclear, cardio);
        // Confirm the source description and code survive consolidation.
        assertEquals(2, values.size());
        var shared = values.getFirst();
        assertEquals(FORMAT_EQUIVALENT, shared.classification());
        assertEquals("CARDIOLOGY", shared.selected());
        assertFalse(shared.uncorroborated());
        assertTrue(shared.evidence().stream().allMatch(e -> "207RC0000X".equals(e.canonicalCode())));
        assertTrue(shared.evidence().stream().anyMatch(e -> "NPPES".equals(e.source())
                && cardio.description().equals(e.original()) && cardio.code().equals(e.taxonomyCode())));
        // Medicare did not report a registry code or a nuclear specialty.
        assertTrue(shared.evidence().stream().anyMatch(e -> "MEDICARE".equals(e.source()) && e.taxonomyCode() == null));
        assertEquals(ADDITIONAL, values.getLast().classification());
        assertEquals("207UN0901X", values.getLast().evidence().getFirst().taxonomyCode());
    }

    // Never infer a mapping from shared words or a contradictory source code.
    @Test
    void leavesUnknownAndContradictoryMappingsAmbiguous() {
        var unknown = new NppesResponse.Taxonomy("999999999X", "Unmapped Cardiology", true);
        var contradictory = new NppesResponse.Taxonomy("207UN0901X", "Cardiology", false);
        var values = specialtyProfile("Cardiology", unknown, contradictory);
        assertEquals(3, values.size());
        assertTrue(values.stream().allMatch(v -> v.classification() == AMBIGUOUS && v.selected() == null));
    }

    // An identical full label can agree without assigning an unreviewed code to Medicare.
    @Test
    void matchesUncodedDescriptionAndPreservesCompetingCodes() {
        var first = new NppesResponse.Taxonomy("207N00000X", "Dermatology", true);
        var shared = specialtyProfile("Dermatology", first);
        assertEquals(1, shared.size());
        assertEquals(EXACT, shared.getFirst().classification());
        assertFalse(shared.getFirst().uncorroborated());
        assertTrue(shared.getFirst().evidence().stream().anyMatch(e -> first.code().equals(e.taxonomyCode())));
        assertTrue(shared.getFirst().evidence().stream().allMatch(e -> e.canonicalCode() == null));
        // Case differences are equivalent, but unrelated identifiers cannot be silently merged.
        assertEquals(FORMAT_EQUIVALENT, specialtyProfile("DERMATOLOGY", first).getFirst().classification());
        var second = new NppesResponse.Taxonomy("999999999X", "Dermatology", false);
        var disputed = specialtyProfile("Dermatology", first, second).getFirst();
        assertEquals(AMBIGUOUS, disputed.classification());
        assertNull(disputed.selected());
        assertEquals(3, disputed.evidence().size());
    }

    // A recognized identifier can establish the specialty without a description.
    @Test
    void usesReportedCodeWhenDescriptionIsAbsent() {
        var values = specialtyProfile("Cardiology", new NppesResponse.Taxonomy("207RC0000X", null, true));
        assertEquals(1, values.size());
        assertEquals(FORMAT_EQUIVALENT, values.getFirst().classification());
        assertFalse(values.getFirst().uncorroborated());
    }

    // Exercise both reconciliation and profile selection using independent in-memory sources.
    private List<UnifiedProviderProfile.Value> specialtyProfile(String label, NppesResponse.Taxonomy... codes) {
        when(registry.findByNpi(NPI)).thenReturn(Optional.of(new NppesResponse.Provider(
                NPI, "NPI-1", null, List.of(), List.of(), List.of(codes))));
        when(medicare.findByNpi(NPI)).thenReturn(List.of(row("Jane", "MD", label)));
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(), List.of(), List.of()));
        return service.profile(NPI).specialties();
    }

    // Combine supported identity fields while retaining extra specialties and disputed phones.
    @Test
    void consolidatesWithoutCrossingSuites() {
        registryFixture();
        when(medicare.findByNpi(NPI)).thenReturn(List.of(row("Jane", "MD")));
        var profile = service.profile(NPI);
        // Verify shared and equivalent evidence retains both original spellings.
        assertEquals(EXACT, profile.name().classification());
        assertEquals("Jane Doe", profile.name().selected());
        assertEquals(FORMAT_EQUIVALENT, profile.credential().classification());
        assertEquals("MD", profile.credential().selected());
        assertEquals(2, profile.credential().evidence().size());
        assertFalse(profile.credential().uncorroborated());
        // Preserve the additional specialty independently of the matched one.
        assertEquals(2, profile.specialties().size());
        assertEquals(ADDITIONAL, profile.specialties().getLast().classification());
        assertTrue(profile.specialties().getLast().uncorroborated());
        // A disagreement in suite one cannot affect suite two.
        assertEquals(2, profile.locations().size());
        var disputed = profile.locations().stream().filter(p -> p.phone().classification() == CONFLICTING)
                .findFirst().orElseThrow();
        assertNull(disputed.phone().selected());
        assertEquals(2, disputed.phone().evidence().size());
        assertTrue(profile.locations().stream().anyMatch(p -> "312-555-0101".equals(p.phone().selected())
                && p.address().selected().contains("STE 2") && p.phone().uncorroborated()));
    }

    // Do not select either side of an ambiguous name or a credential conflict.
    @Test
    void withholdsUnresolvedIdentity() {
        registryFixture();
        when(medicare.findByNpi(NPI)).thenReturn(List.of(row("J", "DO")));
        var profile = service.profile(NPI);
        assertEquals(AMBIGUOUS, profile.name().classification());
        assertNull(profile.name().selected());
        assertEquals(CONFLICTING, profile.credential().classification());
        assertNull(profile.credential().selected());
    }

    // Preserve all surviving observations whether the other source is absent or offline.
    @Test
    void distinguishesMissingAndUnavailable() {
        registryFixture();
        when(medicare.findByNpi(NPI)).thenReturn(List.of())
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("offline"));
        // Compare the same registry evidence against both availability states.
        for (String status : List.of("MISSING", "UNAVAILABLE")) {
            var profile = service.profile(NPI);
            assertEquals(status, profile.sourceStatus().get("MEDICARE"));
            assertEquals(MISSING, profile.name().classification());
            assertTrue(profile.name().uncorroborated());
            assertEquals("Jane Doe", profile.name().selected());
            assertEquals(2, profile.specialties().size());
            assertEquals(2, profile.locations().size());
        }
    }

    // A synthetic-only response must leave real fields empty and retain historical dates separately.
    @Test
    void isolatesDemonstrationsAndValidatesRequests() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new UnifiedProviderController(service)).build();
        // Invalid requests should never trigger source reads.
        mvc.perform(get("/api/providers/invalid/profile")).andExpect(status().isBadRequest());
        verifyNoInteractions(registry, medicare, simulated);
        // Supply only simulated identity and historical service activity.
        var ehr = new SimulatedSourcesService.EhrRecord("a", NPI, true, "Demo Name", List.of("Cardiology"), List.of(), "Demo");
        var claim = new SimulatedSourcesService.ClaimsRecord("b", NPI, true, "Demo", null, null, "2023", "Visits", 3);
        when(simulated.findByNpi(NPI)).thenReturn(new SimulatedSourcesService.Sources(List.of(ehr), List.of(), List.of(claim)));
        // Confirm that the response cannot promote demonstration evidence into real values.
        mvc.perform(get("/api/providers/{npi}/profile", NPI)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name.selected").doesNotExist()).andExpect(jsonPath("$.specialties").isEmpty())
                .andExpect(jsonPath("$.demonstration.historicalEvidence[0].sourceDate").value("2023"))
                .andExpect(jsonPath("$.demonstration.fields[0].evidence[0].original").value("Demo Name"));
        // Each source should be read exactly once per valid request.
        verify(registry).findByNpi(NPI);
        verify(medicare).findByNpi(NPI);
        verify(simulated).findByNpi(NPI);
    }
}
