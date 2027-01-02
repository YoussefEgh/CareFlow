package io.github.youssefegh.careflow;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProviderControllerTest {

    private final ProviderService service = mock(ProviderService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ProviderController(service)).build();

    // Exercise the route and JSON body with an individual provider.
    @Test
    void returnsProvider() throws Exception {
        var location = new NppesResponse.Address("LOCATION", "804 E WOODFIELD RD", "SUITE 100",
                "SCHAUMBURG", "IL", "601734776", "US", "847-605-0030");
        var specialty = new NppesResponse.Taxonomy("207RC0000X", "Cardiovascular Disease", true);
        when(service.findByNpi("1952557316")).thenReturn(Optional.of(new ProviderSearchResult(
                "1952557316", "MARK", "BALEK", "MD", List.of(specialty), List.of(location))));
        mvc.perform(get("/api/providers/1952557316")).andExpect(status().isOk())
                .andExpect(jsonPath("$.npi").value("1952557316"))
                .andExpect(jsonPath("$.specialties[0].code").value("207RC0000X"))
                .andExpect(jsonPath("$.practiceAddresses[0].city").value("SCHAUMBURG"));
    }

    // Reject malformed NPIs before invoking the service.
    @Test
    void rejectsInvalidNpi() throws Exception {
        mvc.perform(get("/api/providers/195255731x")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    // Keep absent providers and upstream failures distinct without exposing details.
    @Test
    void mapsMissingProviderAndUpstreamFailure() throws Exception {
        when(service.findByNpi("1952557316")).thenReturn(Optional.empty())
                .thenThrow(new NppesClient.RegistryFailure("internal failure detail", null));
        mvc.perform(get("/api/providers/1952557316")).andExpect(status().isNotFound());
        mvc.perform(get("/api/providers/1952557316")).andExpect(status().isBadGateway())
                .andExpect(content().string(""));
    }

    // The pre-existing search route remains available.
    @Test
    void preservesSearchRoute() throws Exception {
        when(service.search("Cardiology", "Schaumburg", "IL")).thenReturn(List.of());
        mvc.perform(get("/api/providers").param("specialty", "Cardiology")
                .param("city", "Schaumburg").param("state", "IL"))
                .andExpect(status().isOk()).andExpect(header().string("X-NPPES-Search-Limit", "200"))
                .andExpect(content().json("[]"));
    }
}
