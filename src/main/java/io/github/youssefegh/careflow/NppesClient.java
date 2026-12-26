package io.github.youssefegh.careflow;

import java.time.Duration;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class NppesClient {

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

        // URI variables are encoded by RestClient before the request is sent.
        try {
            NppesResponse response = restClient.get()
                    .uri(uri -> uri.queryParam("version", "2.1")
                            .queryParam("enumeration_type", "NPI-1")
                            .queryParam("taxonomy_description", "{specialty}")
                            .queryParam("address_purpose", "LOCATION")
                            .queryParam("city", "{city}")
                            .queryParam("state", "{state}")
                            .queryParam("limit", 200)
                            .build(specialty, city, state))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(NppesResponse.class);

            // NPPES can return an error document with a successful HTTP status.
            if (response == null || response.resultCount() == null || response.resultCount() < 0
                    || (response.resultCount() > 0 && response.results() == null)) {
                throw new IllegalStateException("NPPES returned an invalid or error response");
            }
            return response;
        }
        catch (RestClientException ex) {
            throw new IllegalStateException("NPPES request failed", ex);
        }
    }
}
