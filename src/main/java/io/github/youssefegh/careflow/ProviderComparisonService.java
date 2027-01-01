package io.github.youssefegh.careflow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

// Compare source evidence without choosing a correct value or modifying source records.
@Service
public class ProviderComparisonService {
    // Match whole directions only in street positions, leaving unit and city names intact.
    private static final Pattern DIRECTION = Pattern.compile(
            "(?<=^[0-9]{1,10} )(NORTH|SOUTH|EAST|WEST)(?= )|(?<= (?:ST|AVE|RD|BLVD|DR|LN|WAY|CT) )(NORTH|SOUTH|EAST|WEST)$");
    private final NppesClient nppes;
    private final MedicareProviderRepository medicare;
    private final SimulatedSourcesService simulated;

    // Reuse the existing source-specific lookup components.
    public ProviderComparisonService(NppesClient nppes, MedicareProviderRepository medicare,
            SimulatedSourcesService simulated) {
        this.nppes = nppes;
        this.medicare = medicare;
        this.simulated = simulated;
    }

    // Preserve each observation and its provenance independently of its comparison result.
    public record Evidence(String source, boolean simulated, String sourceDate, String original, String normalized,
            String taxonomyCode, String canonicalCode) {
        // Non-specialty evidence has no taxonomy identifiers.
        Evidence(String source, boolean simulated, String sourceDate, String original, String normalized) {
            this(source, simulated, sourceDate, original, normalized, null, null);
        }
    }
    // Describe the relationship between observations without assigning fault.
    public enum Classification { EXACT, FORMAT_EQUIVALENT, ADDITIONAL, MISSING, CONFLICTING, AMBIGUOUS }
    // Link each field assessment to its supporting values.
    public record Finding(String field, Classification classification, List<Evidence> evidence) {}
    // Keep the phone and suppression marker with the reporting location.
    public record Location(String source, boolean simulated, String sourceDate, String address1, String address2,
            String city, String state, String postalCode, String phone, boolean suppressed) {}
    // Expose phone findings only for matched addresses.
    public record LocationFinding(Classification classification, List<Location> evidence,
            List<Evidence> addresses, Finding phone) {}
    // Separate current comparisons from historical context.
    public record Group(String label, List<Finding> fields, List<LocationFinding> locations,
            List<Evidence> historicalEvidence) {}
    // Return independent evidence groups and the underlying source records.
    public record Result(String npi, Map<String, String> sourceStatus, Group real, Group demonstration,
            NppesResponse.Provider nppes, List<MedicareProviderRow> medicare,
            SimulatedSourcesService.Sources simulatedSources) {}
    // Adapt each source to the fields shared by the comparison rules.
    record Source(String name, boolean simulated, Map<String, List<String>> fields, List<Location> locations,
            List<NppesResponse.Taxonomy> taxonomies) {
        // Directory sources supply specialty labels without registry codes.
        Source(String name, boolean simulated, Map<String, List<String>> fields, List<Location> locations) {
            this(name, simulated, fields, locations, List.of());
        }
    }

    // Retrieve one NPI and report unavailable sources separately from absent records.
    public Result compare(String npi) {
        // Reject malformed identifiers before contacting any source.
        if (npi == null || !npi.matches("[0-9]{10}")) {
            throw new IllegalArgumentException("NPI must contain exactly 10 digits");
        }
        // Keep independently retrieved real and demonstration evidence separate.
        Map<String, String> status = new LinkedHashMap<>();
        NppesResponse.Provider provider = null;
        List<MedicareProviderRow> rows = List.of();
        SimulatedSourcesService.Sources demo = new SimulatedSourcesService.Sources(List.of(), List.of(), List.of());
        List<Source> realSources = new ArrayList<>();
        List<Source> demoSources = new ArrayList<>();
        List<Evidence> historical = new ArrayList<>();
        // Distinguish an absent NPPES record from a failed request.
        try {
            provider = nppes.findByNpi(npi).orElse(null);
            status.put("NPPES", provider == null ? "MISSING" : "AVAILABLE");
            realSources.add(nppesSource(provider));
        }
        // Keep the Medicare lookup available after an NPPES failure.
        catch (RuntimeException ex) {
            status.put("NPPES", "UNAVAILABLE");
        }
        // Retrieve Medicare rows by their indexed NPI.
        try {
            rows = medicare.findByNpi(npi);
            status.put("MEDICARE", rows.isEmpty() ? "MISSING" : "AVAILABLE");
            realSources.add(medicareSource(rows));
        }
        // Distinguish a failed database lookup from an empty enrollment list.
        catch (RuntimeException ex) {
            status.put("MEDICARE", "UNAVAILABLE");
        }
        // Retrieve simulated sources separately and retain historical claims as context.
        try {
            demo = simulated.findByNpi(npi);
            status.put("SIMULATED_EHR", demo.ehr().isEmpty() ? "MISSING" : "AVAILABLE");
            status.put("SIMULATED_PAYER", demo.payer().isEmpty() ? "MISSING" : "AVAILABLE");
            status.put("SIMULATED_CLAIMS", demo.claims().isEmpty() ? "MISSING" : "AVAILABLE");
            demoSources.add(ehrSource(demo.ehr()));
            demoSources.add(payerSource(demo.payer()));
            // Keep historical service activity out of current-provider comparisons.
            for (var claim : demo.claims()) {
                historical.add(new Evidence("SIMULATED_CLAIMS", true, claim.serviceYear(),
                        claim.serviceCategory() + " (" + claim.serviceCount() + ")", null));
            }
        }
        // Mark the shared MongoDB lookup failure across all three categories.
        catch (RuntimeException ex) {
            status.put("SIMULATED_EHR", "UNAVAILABLE");
            status.put("SIMULATED_PAYER", "UNAVAILABLE");
            status.put("SIMULATED_CLAIMS", "UNAVAILABLE");
        }
        // Return original records alongside separately grouped findings.
        return new Result(npi, status, group("Real source evidence", realSources, List.of()),
                group("Demonstration data; not real evidence", demoSources, historical), provider, rows, demo);
    }

    // Gather source-specific fields while preserving multiple specialties and locations.
    static Source nppesSource(NppesResponse.Provider p) {
        Map<String, List<String>> fields = fields();
        List<Location> locations = new ArrayList<>();
        // Retain only available identity, specialty and practice-location information.
        if (p != null) {
            // Allow providers with incomplete profiles to retain location evidence.
            if (p.basic() != null) {
                add(fields, "name", join(p.basic().firstName(), p.basic().lastName()));
                add(fields, "credential", p.basic().credential());
            }
            // Exclude mailing addresses from practice-location comparisons.
            for (var a : safe(p.addresses())) {
                // Require an explicit practice designation in the mixed address list.
                if (a != null && "LOCATION".equalsIgnoreCase(a.addressPurpose())) locations.add(nppesLocation(a));
            }
            // Include secondary practice locations when their purpose permits it.
            for (var a : safe(p.practiceLocations())) {
                // Accept secondary practices with an omitted purpose.
                if (a != null && (a.addressPurpose() == null || "LOCATION".equalsIgnoreCase(a.addressPurpose())))
                    locations.add(nppesLocation(a));
            }
        }
        // Keep codes attached even when multiple taxonomies share a description.
        return new Source("NPPES", false, fields, locations, p == null ? List.of() : safe(p.taxonomies()));
    }

    // Retain each Medicare enrollment and hide suppressed second address lines from matching.
    static Source medicareSource(List<MedicareProviderRow> rows) {
        Map<String, List<String>> fields = fields();
        List<Location> locations = new ArrayList<>();
        // Preserve each enrollment's identity and address evidence.
        for (var r : rows) {
            add(fields, "name", join(r.firstName(), r.lastName()));
            add(fields, "credential", r.credential());
            // Collect all separately reported specialties.
            for (String specialty : new String[] {r.primarySpecialty(), r.secondarySpecialty1(),
                    r.secondarySpecialty2(), r.secondarySpecialty3(), r.secondarySpecialty4()}) {
                add(fields, "specialty", specialty);
            }
            // Do not compare an address line marked as suppressed.
            boolean suppressed = StringUtils.hasText(r.addressLine2Suppressed())
                    && !"N".equalsIgnoreCase(r.addressLine2Suppressed().trim());
            locations.add(new Location("MEDICARE", false, null, r.addressLine1(),
                    suppressed ? null : r.addressLine2(), r.city(), r.state(), r.postalCode(), r.phone(), suppressed));
        }
        return new Source("MEDICARE", false, fields, locations);
    }

    // Treat all records from synthetic collections as demonstration data regardless of their flags.
    private static Source ehrSource(List<SimulatedSourcesService.EhrRecord> rows) {
        Map<String, List<String>> fields = fields();
        List<Location> locations = new ArrayList<>();
        // Collect the EHR's provider, specialties and practice locations.
        for (var r : rows) {
            add(fields, "name", r.providerName());
            // Retain secondary specialties for comparison.
            for (String s : safe(r.specialties())) add(fields, "specialty", s);
            // Skip missing practice entries while preserving distinct locations.
            for (var p : safe(r.practices())) if (p != null) locations.add(demoLocation("SIMULATED_EHR", p));
        }
        return new Source("SIMULATED_EHR", true, fields, locations);
    }

    // Keep payer participation in the original records rather than treating it as provider identity.
    private static Source payerSource(List<SimulatedSourcesService.PayerRecord> rows) {
        Map<String, List<String>> fields = fields();
        List<Location> locations = new ArrayList<>();
        // Collect directory evidence without inferring current participation elsewhere.
        for (var r : rows) {
            add(fields, "name", r.providerName());
            add(fields, "specialty", r.specialty());
            // Allow participation records without a directory address.
            if (r.directoryLocation() != null) locations.add(demoLocation("SIMULATED_PAYER", r.directoryLocation()));
        }
        return new Source("SIMULATED_PAYER", true, fields, locations);
    }

    // Compare only sources in the same real or demonstration group.
    private static Group group(String label, List<Source> sources, List<Evidence> historical) {
        List<Finding> findings = new ArrayList<>();
        List<LocationFinding> locations = new ArrayList<>();
        // Compare each distinct source pair within this evidence group.
        for (int i = 0; i < sources.size(); i++) {
            // Skip self-comparisons and previously visited pairs.
            for (int j = i + 1; j < sources.size(); j++) {
                Source a = sources.get(i), b = sources.get(j);
                // Apply the same rules to each shared provider field.
                for (String field : List.of("name", "credential")) {
                    compareValues(field, a, b, findings);
                }
                // Compare complete specialty sets within this evidence group.
                findings.addAll(SpecialtyNormalizer.compare(a, b));
                compareLocations(a.locations(), b.locations(), locations);
            }
        }
        return new Group(label, List.copyOf(findings), List.copyOf(locations), List.copyOf(historical));
    }

    // Match all values against their counterparts before classifying unmatched information.
    private static void compareValues(String field, Source a, Source b, List<Finding> output) {
        List<String> left = a.fields().get(field), right = b.fields().get(field);
        // Identify missing evidence without treating it as disagreement.
        if (left.isEmpty() || right.isEmpty()) {
            output.add(new Finding(field, Classification.MISSING, List.of(
                    evidence(a, field, left.isEmpty() ? null : left.getFirst()),
                    evidence(b, field, right.isEmpty() ? null : right.getFirst()))));
            return;
        }
        // Classify matches and unresolved differences for each reported value.
        for (String value : left) {
            // Look for a normalized counterpart before assessing disagreement.
            String match = right.stream().filter(v -> Objects.equals(normalize(field, value), normalize(field, v)))
                    .findFirst().orElse(null);
            // Distinguish identical values from recognized formatting differences.
            if (match != null) {
                output.add(finding(field, value.equals(match) ? Classification.EXACT : Classification.FORMAT_EQUIVALENT,
                        a, value, b, match));
            }
            // Avoid declaring uncertain identities or extra specialties incorrect.
            else {
                Classification result = left.size() > 1 || right.size() > 1 || initialName(field, value, right.getFirst())
                        ? Classification.AMBIGUOUS : Classification.CONFLICTING;
                output.add(finding(field, result, a, value, b, right.getFirst()));
            }
        }
        // Report extra set members without relabeling a single-valued conflict as additional.
        if (left.size() > 1 || right.size() > 1) {
            // Check the second source for additional values.
            for (String value : right) {
                // Exclude values already represented by a normalized match.
                if (left.stream().noneMatch(v -> Objects.equals(normalize(field, value), normalize(field, v))))
                    output.add(finding(field, Classification.ADDITIONAL, a, null, b, value));
            }
        }
    }

    // Compare phones only for locations with a complete, unambiguous address match.
    private static void compareLocations(List<Location> left, List<Location> right, List<LocationFinding> output) {
        // Associate locations before considering their phone numbers.
        for (Location a : left) {
            List<Location> matches = right.stream().filter(b -> sameLocation(a, b)).toList();
            // Compare phones only when a single corresponding location exists.
            if (matches.size() == 1 && left.stream().filter(other -> sameLocation(other, matches.getFirst())).count() == 1) {
                Location b = matches.getFirst();
                Classification address = address(a).equals(address(b)) ? Classification.EXACT
                        : Classification.FORMAT_EQUIVALENT;
                // Separate missing numbers from formatting differences and conflicts.
                Classification phone = !StringUtils.hasText(a.phone()) || !StringUtils.hasText(b.phone())
                        ? Classification.MISSING : a.phone().equals(b.phone()) ? Classification.EXACT
                        : Objects.equals(normalize("phone", a.phone()), normalize("phone", b.phone()))
                        ? Classification.FORMAT_EQUIVALENT : Classification.CONFLICTING;
                output.add(new LocationFinding(address, List.of(a, b), List.of(addressEvidence(a), addressEvidence(b)),
                        new Finding("phone", phone,
                        List.of(locationEvidence(a, "phone"), locationEvidence(b, "phone")))));
            }
            // Leave incomplete or multiply matched locations unresolved.
            else {
                boolean uncertain = !complete(a) || !matches.isEmpty()
                        || right.stream().anyMatch(b -> potentiallySameLocation(a, b));
                Classification result = right.isEmpty() ? Classification.MISSING
                        : uncertain ? Classification.AMBIGUOUS : Classification.ADDITIONAL;
                output.add(new LocationFinding(result, List.of(a), List.of(addressEvidence(a)), null));
            }
        }
        // Preserve locations found only in the second source.
        for (Location b : right) {
            // Avoid repeating addresses already paired with the first source.
            if (output.stream().noneMatch(finding -> finding.evidence().size() == 2 && finding.evidence().contains(b)))
                output.add(new LocationFinding(left.isEmpty() ? Classification.MISSING
                        : !complete(b) || left.stream().anyMatch(a -> potentiallySameLocation(a, b))
                        ? Classification.AMBIGUOUS : Classification.ADDITIONAL,
                        List.of(b), List.of(addressEvidence(b)), null));
        }
    }

    // Accept one trailing suite identifier, preserving leading zeros and internal hyphens.
    private static final Pattern SUITE = Pattern.compile(
            "^(?:(.+?)\\s+)?(?:STE\\s+#?\\s*|#\\s*)([A-Z0-9]+(?:-[A-Z0-9]+)*)$");

    // Keep street directions separate from suite syntax for postal corroboration.
    private record Premise(String street, String unit, boolean uncertain) {
        // Apply cardinal abbreviations only to the extracted street.
        String directionalStreet() {
            return DIRECTION.matcher(street).replaceAll(match -> match.group().substring(0, 1));
        }
    }

    // Parse inline and second-line suites without interpreting apartment or building numbers as suites.
    private static Premise premise(Location location) {
        String street = Objects.toString(normalize("address", location.address1()), "");
        String unit = Objects.toString(normalize("address", location.address2()), "");
        // Keep an incomplete inline marker associated with its building for review.
        if (unit.isEmpty() && street.matches(".+ (?:STE|#)$")) {
            return new Premise(street.substring(0, street.lastIndexOf(' ')), "", true);
        }
        var match = SUITE.matcher(unit.isEmpty() ? street : unit);
        // Only move a trailing unit when the street remains intact and no other unit is present.
        if (match.matches() && (unit.isEmpty() == (match.group(1) != null))) {
            String base = unit.isEmpty() ? match.group(1) : street;
            // Protect explicit unit types and numbered routes from generic hash notation.
            if (!base.matches(".*\\b(APT|APARTMENT|UNIT|BLDG|BUILDING|STE|ROUTE|HWY|HIGHWAY|PO BOX)\\b.*")
                    && !base.contains("#")) {
                return new Premise(base, "STE " + match.group(2), location.suppressed());
            }
        }
        // Incomplete suite markers cannot establish an exact practice match.
        boolean incomplete = (street + " " + unit).trim().matches(".*(?:\\bSTE|#)$");
        return new Premise(street, unit, location.suppressed() || incomplete);
    }

    // Require known street, city and state and avoid joining locations with uncertain suites.
    private static boolean sameLocation(Location a, Location b) {
        Premise left = premise(a), right = premise(b);
        return complete(a) && complete(b) && !left.uncertain() && !right.uncertain()
                && left.directionalStreet().equals(right.directionalStreet()) && supportedDirection(a, b, left, right)
                && left.unit().equals(right.unit())
                && normalize("address", a.city()).equals(normalize("address", b.city()))
                && normalize("address", a.state()).equals(normalize("address", b.state()))
                && (!StringUtils.hasText(a.postalCode()) || !StringUtils.hasText(b.postalCode())
                    || postal(a).equals(postal(b)));
    }

    // Compare ZIP+4 with or without its separator while retaining the reported text.
    private static String postal(Location location) {
        return Objects.toString(location.postalCode(), "").trim().replaceFirst("^([0-9]{5})-([0-9]{4})$", "$1$2");
    }

    // Require a shared ZIP for directional substitutions and ZIP+4 when the direction may be the street name.
    private static boolean supportedDirection(Location a, Location b, Premise left, Premise right) {
        // Ordinary matches need no extra corroboration.
        if (left.street().equals(right.street())) return true;
        boolean standalone = left.directionalStreet().matches("[0-9]+ [NSEW] [^ ]+");
        return postal(a).equals(postal(b)) && postal(a).matches(standalone ? "[0-9]{9}" : "[0-9]{5}([0-9]{4})?");
    }

    // Flag same-building records as uncertain when a suite or another component is unavailable.
    private static boolean potentiallySameLocation(Location a, Location b) {
        Premise left = premise(a), right = premise(b);
        return StringUtils.hasText(a.address1()) && StringUtils.hasText(b.address1())
                && left.directionalStreet().equals(right.directionalStreet())
                && Objects.equals(normalize("address", a.city()), normalize("address", b.city()))
                && Objects.equals(normalize("address", a.state()), normalize("address", b.state()))
                && (left.unit().isEmpty() || right.unit().isEmpty() || left.uncertain() || right.uncertain()
                    || left.unit().equals(right.unit()));
    }

    // Normalize only uncontroversial formatting and explicitly recognized specialty labels.
    static String normalize(String field, String value) {
        // Preserve missing input as missing evidence.
        if (!StringUtils.hasText(value)) return null;
        String v = value.trim().toUpperCase(Locale.ROOT);
        // Normalize phone punctuation and the North American country prefix.
        if ("phone".equals(field)) {
            String digits = v.replaceAll("[^0-9]", "");
            return digits.length() == 11 && digits.startsWith("1") ? digits.substring(1) : digits;
        }
        // Normalize case and punctuation before applying field-specific mappings.
        v = v.replaceAll("[.,]", "").replaceAll("\\s+", " ");
        // Apply only familiar address abbreviations.
        if ("address".equals(field)) {
            v = v.replaceAll("\\bSTREET\\b", "ST").replaceAll("\\bAVENUE\\b", "AVE")
                    .replaceAll("\\bBOULEVARD\\b", "BLVD").replaceAll("\\bSUITE\\b", "STE");
        }
        return v;
    }

    // Detect an initial where the missing name cannot safely establish identity.
    private static boolean initialName(String field, String a, String b) {
        // Apply initial matching only to names.
        if (!"name".equals(field)) return false;
        String[] left = normalize(field, a).split(" "), right = normalize(field, b).split(" ");
        return left.length > 1 && right.length > 1 && left[left.length - 1].equals(right[right.length - 1])
                && (left[0].length() == 1 || right[0].length() == 1)
                && left[0].charAt(0) == right[0].charAt(0);
    }

    // Build small evidence objects without changing the underlying source values.
    private static Finding finding(String field, Classification c, Source a, String x, Source b, String y) {
        return new Finding(field, c, List.of(evidence(a, field, x), evidence(b, field, y)));
    }
    // Keep the address as reported alongside its conservative comparison form.
    static Evidence addressEvidence(Location l) {
        String value = address(l);
        // Display the same street and suite components used for comparison.
        Premise site = premise(l);
        String normalized = String.join("|", site.directionalStreet(), site.unit(),
                Objects.toString(normalize("address", l.city()), ""), Objects.toString(normalize("address", l.state()), ""),
                Objects.toString(normalize("address", l.postalCode()), ""));
        return new Evidence(l.source(), l.simulated(), l.sourceDate(), value, normalized);
    }
    // Attach source identity to an original and normalized field value.
    static Evidence evidence(Source s, String field, String value) {
        return new Evidence(s.name(), s.simulated(), null, value, normalize(field, value));
    }
    // Attach a practice location's source to its phone evidence.
    static Evidence locationEvidence(Location l, String field) {
        return new Evidence(l.source(), l.simulated(), l.sourceDate(), l.phone(), normalize(field, l.phone()));
    }
    // Require enough address components for conservative matching.
    private static boolean complete(Location l) {
        return StringUtils.hasText(l.address1()) && StringUtils.hasText(l.city()) && StringUtils.hasText(l.state());
    }
    // Preserve all address components in their original order.
    private static String address(Location l) {
        return String.join("|", Objects.toString(l.address1(), ""), Objects.toString(l.address2(), ""),
                Objects.toString(l.city(), ""), Objects.toString(l.state(), ""), Objects.toString(l.postalCode(), ""));
    }
    // Convert an NPPES practice address without changing its values.
    private static Location nppesLocation(NppesResponse.Address a) {
        return new Location("NPPES", false, null, a.address1(), a.address2(), a.city(), a.state(),
                a.postalCode(), a.telephoneNumber(), false);
    }
    // Label synthetic practice locations independently of real sources.
    private static Location demoLocation(String source, SimulatedSourcesService.Practice p) {
        return new Location(source, true, null, p.address(), null, p.city(), p.state(), null, p.phone(), false);
    }
    // Initialize the shared set of fields used by each source adapter.
    private static Map<String, List<String>> fields() {
        Map<String, List<String>> values = new LinkedHashMap<>();
        // Give missing fields an empty list for consistent comparisons.
        for (String field : List.of("name", "credential", "specialty")) values.put(field, new ArrayList<>());
        return values;
    }
    // Skip blank and duplicate source values without altering their spelling.
    private static void add(Map<String, List<String>> fields, String field, String value) {
        // Retain the first occurrence of each reported spelling.
        if (StringUtils.hasText(value) && !fields.get(field).contains(value)) fields.get(field).add(value);
    }
    // Combine available name components without introducing blank values.
    private static String join(String a, String b) {
        String value = Stream.of(a, b).filter(StringUtils::hasText).reduce((x, y) -> x + " " + y).orElse(null);
        return value;
    }
    // Treat absent source lists as empty collections.
    private static <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }
}
