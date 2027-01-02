package io.github.youssefegh.careflow;

import java.time.Duration;
import java.net.URI;
import java.util.Optional;
import java.util.function.Function;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

@Component
public class NppesClient {
    // Expose the upstream page cap independently of local filtering and deduplication.
    static final int SEARCH_LIMIT = 200;

    // Identify registry failures without intercepting unrelated application errors.
    static final class RegistryFailure extends IllegalStateException {
        // Retain the external cause for diagnostics without exposing it to callers over HTTP.
        RegistryFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final RestClient restClient;

    public NppesClient(RestClient.Builder builder) {
        // Bound connection and response waits for the external API.
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = builder.baseUrl("https://npiregistry.cms.hhs.gov/api/")
                .requestFactory(requestFactory)
                .build();
    }

    public NppesResponse search(String specialty, String city, String state) {
        if (!StringUtils.hasText(specialty) || !StringUtils.hasText(city) || !StringUtils.hasText(state)) {
            throw new IllegalArgumentException("Specialty, city and state are required");
        }

        return request(uri -> uri.queryParam("enumeration_type", "NPI-1")
                .queryParam("taxonomy_description", "{specialty}")
                .queryParam("address_purpose", "LOCATION")
                .queryParam("city", "{city}")
                .queryParam("state", "{state}")
                .queryParam("limit", SEARCH_LIMIT)
                .build(specialty, city, state));
    }

    public Optional<NppesResponse.Provider> findByNpi(String npi) {
        if (npi == null || !npi.matches("[0-9]{10}")) {
            throw new IllegalArgumentException("NPI must contain exactly 10 digits");
        }

        NppesResponse response = request(uri -> uri.queryParam("enumeration_type", "NPI-1")
                .queryParam("number", "{npi}").build(npi));
        if (response.resultCount() == 0) {
            return Optional.empty();
        }
        NppesResponse.Provider provider = response.results().get(0);
        if (response.resultCount() != 1 || provider == null || !npi.equals(provider.number())
                || !"NPI-1".equals(provider.enumerationType())) {
            throw new RegistryFailure("NPPES returned an invalid or error response", null);
        }
        return Optional.of(provider);
    }

    // Share API versioning, response validation and external failure handling.
    private NppesResponse request(Function<UriBuilder, URI> buildUri) {
        try {
            NppesResponse response = restClient.get()
                    .uri(uri -> buildUri.apply(uri.queryParam("version", "2.1")))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(NppesResponse.class);

            // NPPES can return an error document with a successful HTTP status.
            if (response == null || response.resultCount() == null || response.resultCount() < 0
                    || (response.results() == null && response.resultCount() > 0)
                    || (response.results() != null && response.results().size() != response.resultCount())) {
                throw new RegistryFailure("NPPES returned an invalid or error response", null);
            }
            return response;
        }
        // Translate transport, HTTP and response conversion failures at the registry boundary.
        catch (RestClientException ex) {
            throw new RegistryFailure("NPPES request failed", ex);
        }
    }
}
