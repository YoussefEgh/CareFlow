package io.github.youssefegh.careflow;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

// Represents the NPPES API response. Jackson maps JSON fields
// to Java records and ignores fields outside our data model.
@JsonIgnoreProperties(ignoreUnknown = true)
public record NppesResponse(
        @JsonProperty("result_count") Integer resultCount,
        List<Provider> results) {

    // Groups a provider's identity, personal information,
    // addresses and medical specialties.
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Provider(
            String number,
            @JsonProperty("enumeration_type") String enumerationType,
            Basic basic,
            List<Address> addresses,
            @JsonProperty("practiceLocations") List<Address> practiceLocations,
            List<Taxonomy> taxonomies) {
    }

    // Captures the provider's name, professional credentials
    // and registration status.
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Basic(
            @JsonProperty("first_name") String firstName,
            @JsonProperty("last_name") String lastName,
            String credential,
            String status) {
    }

    // Preserves address purpose to distinguish mailing addresses
    // from physical practice locations during reconciliation.
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Address(
            @JsonProperty("address_purpose") String addressPurpose,
            @JsonProperty("address_1") String address1,
            @JsonProperty("address_2") String address2,
            String city,
            String state,
            @JsonProperty("postal_code") String postalCode,
            @JsonProperty("country_code") String countryCode,
            @JsonProperty("telephone_number") String telephoneNumber) {
    }

    // Preserves all medical specialties so searches can match
    // both primary and secondary classifications.
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Taxonomy(
            String code,
            @JsonProperty("desc") String description,
            Boolean primary) {
    }
}
