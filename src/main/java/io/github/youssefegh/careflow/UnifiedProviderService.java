package io.github.youssefegh.careflow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import io.github.youssefegh.careflow.ProviderComparisonService.*;
import io.github.youssefegh.careflow.UnifiedProviderProfile.*;

import static io.github.youssefegh.careflow.ProviderComparisonService.Classification.*;

// Consolidate one comparison without persisting decisions or ranking sources.
@Service
public class UnifiedProviderService {
    private final ProviderComparisonService comparisons;

    // Keep all external reads behind the existing comparison service.
    public UnifiedProviderService(ProviderComparisonService comparisons) {
        this.comparisons = comparisons;
    }

    // Reuse the returned records when a missing counterpart prevented pairwise comparison.
    public UnifiedProviderProfile profile(String npi) {
        Result result = comparisons.compare(npi);
        List<Source> sources = List.of(ProviderComparisonService.nppesSource(result.nppes()),
                ProviderComparisonService.medicareSource(result.medicare()));
        // Pass demonstration findings through without using them in any selection.
        return new UnifiedProviderProfile(npi, result.sourceStatus(), identity("name", result.real(), sources),
                identity("credential", result.real(), sources), specialties(result.real(), sources),
                practices(result.real(), sources), result.demonstration());
    }

    // Retain observations omitted from pairwise findings, including single-source specialties.
    private static List<Evidence> observations(String field, Group real, List<Source> sources) {
        var compared = real.fields().stream().filter(f -> field.equals(f.field())).flatMap(f -> f.evidence().stream());
        var reported = sources.stream().flatMap(s -> s.fields().get(field).stream()
                .map(v -> ProviderComparisonService.evidence(s, field, v)));
        // Prefer dated comparison evidence over the same observation rebuilt from a source record.
        var unique = new TreeMap<String, Evidence>();
        Stream.concat(compared, reported).filter(e -> !e.simulated() && StringUtils.hasText(e.original()))
                .forEach(e -> unique.putIfAbsent(e.source() + "|" + e.original(), e));
        return List.copyOf(unique.values());
    }

    // Withhold a single identity value whenever competing interpretations remain.
    private static Value identity(String field, Group real, List<Source> sources) {
        var evidence = observations(field, real, sources);
        var rules = real.fields().stream().filter(f -> field.equals(f.field()))
                .map(Finding::classification).toList();
        // Preserve explicit disagreements even when another enrollment agrees.
        if (rules.contains(CONFLICTING)) return select(CONFLICTING, evidence);
        // Multiple distinct names or credentials cannot be resolved by list order.
        if (rules.contains(AMBIGUOUS) || evidence.stream().map(Evidence::normalized).distinct().count() > 1) {
            return select(AMBIGUOUS, evidence);
        }
        return select(rules.contains(FORMAT_EQUIVALENT) ? FORMAT_EQUIVALENT : rules.stream().findFirst().orElse(MISSING),
                evidence);
    }

    // Reuse the engine's specialty groups without reinterpreting taxonomy descriptions.
    private static List<Value> specialties(Group real, List<Source> sources) {
        var findings = real.fields().stream().filter(f -> "specialty".equals(f.field())).toList();
        // Recover single-source evidence when a failed lookup prevented pairwise comparison.
        if (findings.isEmpty()) {
            findings = SpecialtyNormalizer.compare(sources.getFirst(), sources.getLast());
        }
        // Exclude empty placeholders while preserving codes that lack a description.
        return findings.stream().map(f -> select(f.classification(), f.evidence()))
                .filter(value -> !value.evidence().isEmpty()).toList();
    }

    // Preserve Phase 6 location boundaries and keep unmatched phones attached to their own site.
    private static List<Practice> practices(Group real, List<Source> sources) {
        List<Practice> sites = new ArrayList<>();
        // Use only the phone comparison supplied for this exact location pair.
        for (var site : real.locations()) {
            sites.add(practice(site.classification(), site.addresses(), site.evidence(), site.phone()));
        }
        // Recover unpaired observations after an outage or a multiple-candidate match.
        var included = real.locations().stream().flatMap(l -> l.evidence().stream()).toList();
        for (Location site : sources.stream().flatMap(s -> s.locations().stream()).distinct().toList()) {
            // Leave competing sites unresolved when the engine could not pair them uniquely.
            if (!included.contains(site)) {
                sites.add(practice(included.isEmpty() ? MISSING : AMBIGUOUS,
                        List.of(ProviderComparisonService.addressEvidence(site)), List.of(site), null));
            }
        }
        // Use stable ordering without collapsing distinct suites or contact numbers.
        return sites.stream().distinct().sorted(Comparator.comparing(p -> p.observations().toString())).toList();
    }

    // Avoid selecting phones for uncertain locations or treating empty address separators as data.
    private static Practice practice(Classification rule, List<Evidence> addresses, List<Location> sites, Finding phone) {
        var usable = addresses.stream().filter(e -> StringUtils.hasText(e.original().replace("|", ""))).toList();
        var numbers = phone == null ? sites.stream().map(s -> ProviderComparisonService.locationEvidence(s, "phone"))
                .toList() : phone.evidence();
        Classification phoneRule = rule == AMBIGUOUS || rule == CONFLICTING ? rule
                : phone == null ? MISSING : phone.classification();
        return new Practice(select(rule, usable), select(phoneRule, numbers), List.copyOf(sites));
    }

    // Select only supported values and distinguish a lone observation from complete absence.
    private static Value select(Classification rule, List<Evidence> evidence) {
        var present = evidence.stream().filter(e -> !e.simulated()
                && (StringUtils.hasText(e.original()) || StringUtils.hasText(e.taxonomyCode()))).toList();
        // Empty fields have neither a selected value nor a source to corroborate.
        if (present.isEmpty()) return new Value(null, MISSING, false, List.of());
        // Preserve the reported spelling unless reconciliation established formatting equivalence.
        String selected = switch (rule) {
            case CONFLICTING, AMBIGUOUS -> null;
            case FORMAT_EQUIVALENT -> present.getFirst().normalized();
            case EXACT, ADDITIONAL, MISSING -> StringUtils.hasText(present.getFirst().original())
                    ? present.getFirst().original() : present.getFirst().normalized();
        };
        return new Value(selected, rule, present.stream().map(Evidence::source).distinct().count() == 1, present);
    }
}
