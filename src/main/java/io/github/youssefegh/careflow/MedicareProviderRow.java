package io.github.youssefegh.careflow;

// Preserve the source row's enrollment, specialties and location without collapsing affiliations.
public record MedicareProviderRow(
        String npi, String individualPacId, String enrollmentId,
        String firstName, String lastName, String middleName, String suffix, String credential,
        String primarySpecialty, String secondarySpecialty1, String secondarySpecialty2,
        String secondarySpecialty3, String secondarySpecialty4, String allSecondarySpecialties,
        String facilityName, String organizationPacId, String organizationMemberCount,
        String addressLine1, String addressLine2, String addressLine2Suppressed,
        String city, String state, String postalCode, String phone, String addressId) {
}
