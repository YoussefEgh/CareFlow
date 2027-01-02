package io.github.youssefegh.careflow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.util.StringUtils;

import io.github.youssefegh.careflow.ProviderComparisonService.*;

import static io.github.youssefegh.careflow.ProviderComparisonService.Classification.*;

// Match complete specialty labels using reviewed taxonomy equivalents only.
final class SpecialtyNormalizer {
    // CMS Medicare taxonomy crosswalk, specialty 06, and NUCC taxonomy 23.0, Nuclear Cardiology.
    private static final Map<String, String> CODES = Map.of(
            "CARDIOLOGY", "207RC0000X",
            "CARDIOVASCULAR DISEASE", "207RC0000X",
            "CARDIOVASCULAR DISEASE (CARDIOLOGY)", "207RC0000X",
            "INTERNAL MEDICINE, CARDIOVASCULAR DISEASE", "207RC0000X",
            "NUCLEAR CARDIOLOGY", "207UN0901X",
            "NUCLEAR MEDICINE, NUCLEAR CARDIOLOGY", "207UN0901X");

    // Keep the display label independent of the identifier used to group evidence.
    private static final Map<String, String> LABELS = Map.of(
            "207RC0000X", "CARDIOLOGY", "207UN0901X", "NUCLEAR CARDIOLOGY");

    // Keep the mapping stateless across provider requests.
    private SpecialtyNormalizer() {}

    // Compare only the two sources supplied by the caller, preserving every distinct observation.
    static List<Finding> compare(Source a, Source b) {
        var groups = new TreeMap<String, List<Evidence>>();
        // Registry taxonomies retain their codes while other sources provide labels alone.
        for (Source source : List.of(a, b)) {
            // Ignore null registry entries without losing code-only specialties.
            for (var taxonomy : source.taxonomies()) {
                // Skip placeholders in partially populated registry responses.
                if (taxonomy != null) add(groups, source, taxonomy.description(), taxonomy.code());
            }
            // Apply the same reviewed aliases to uncoded directory labels.
            for (String label : source.fields().get("specialty")) {
                add(groups, source, label, null);
            }
        }
        // Retain a missing finding when neither source supplied a specialty.
        if (groups.isEmpty()) {
            return List.of(new Finding("specialty", MISSING, List.of(
                    ProviderComparisonService.evidence(a, "specialty", null),
                    ProviderComparisonService.evidence(b, "specialty", null))));
        }
        // Compare unmatched labels only against other unmatched observations.
        var unmatched = groups.values().stream().filter(SpecialtyNormalizer::singleSource)
                .map(List::getFirst).toList();
        boolean missing = groups.values().stream().flatMap(List::stream).map(Evidence::source).distinct().count() == 1;
        List<Finding> findings = new ArrayList<>();
        // Sort evidence so database row order cannot select a different spelling.
        for (var group : groups.values()) {
            group.sort(Comparator.comparing(Evidence::source).thenComparing(Evidence::original,
                    Comparator.nullsLast(Comparator.naturalOrder())));
            findings.add(new Finding("specialty", classify(group, unmatched, missing), List.copyOf(group)));
        }
        return findings;
    }

    // Preserve unknown codes and quarantine contradictory code-label combinations.
    private static void add(Map<String, List<Evidence>> groups, Source source, String original, String code) {
        String label = StringUtils.hasText(original) ? original.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ") : "";
        String reported = StringUtils.hasText(code) ? code.trim().toUpperCase(Locale.ROOT) : "";
        // Do not create a specialty for an empty taxonomy entry.
        if (label.isEmpty() && reported.isEmpty()) return;
        String alias = CODES.get(label);
        String canonical = LABELS.containsKey(reported) ? reported : alias;
        // Never override a conflicting or unreviewed taxonomy identifier with a synonym.
        if (reported.matches("[A-Z0-9]{10}") && alias != null && !reported.equals(alias)) canonical = null;
        // Match full unreviewed labels across sources without assigning a code to the uncoded source.
        String key = canonical != null ? canonical : label.isEmpty() ? "code:" + reported : "label:" + label;
        String normalized = canonical == null ? (label.isEmpty() ? reported : label) : LABELS.get(canonical);
        Evidence value = new Evidence(source.name(), source.simulated(), null, original, normalized, code, canonical);
        var group = groups.computeIfAbsent(key, ignored -> new ArrayList<>());
        // Repeated enrollment rows do not provide independent confirmation.
        if (!group.contains(value)) group.add(value);
    }

    // Distinguish repeated reports from agreement across independent sources.
    private static boolean singleSource(List<Evidence> group) {
        return group.stream().map(Evidence::source).distinct().count() == 1;
    }

    // Withhold equivalence when unmatched descriptions lack a reviewed relationship.
    private static Classification classify(List<Evidence> group, List<Evidence> unmatched, boolean missing) {
        Evidence first = group.getFirst();
        // Identical descriptions cannot settle competing taxonomy identifiers.
        if (group.stream().map(Evidence::taxonomyCode).filter(StringUtils::hasText)
                .map(code -> code.trim().toUpperCase(Locale.ROOT)).distinct().count() > 1) return AMBIGUOUS;
        // A reviewed label with a competing code requires review even in isolation.
        if (first.canonicalCode() == null && CODES.containsKey(first.normalized())) return AMBIGUOUS;
        // Shared identifiers establish equivalence even when source descriptions differ.
        if (!singleSource(group)) {
            return group.stream().map(Evidence::original).distinct().count() == 1 ? EXACT : FORMAT_EQUIVALENT;
        }
        // Absence alone cannot establish disagreement.
        if (missing) return MISSING;
        // Distinct recognized concepts remain additional, while unknown relationships stay unresolved.
        boolean uncertain = unmatched.stream().anyMatch(other -> !other.source().equals(first.source())
                && (other.canonicalCode() == null || first.canonicalCode() == null));
        return uncertain ? AMBIGUOUS : ADDITIONAL;
    }
}
