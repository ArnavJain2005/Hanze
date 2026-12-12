package org.ecosphere.srg.findings;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One deterministic, traceable highlight. */
public record Finding(
        String id,
        String ruleId,
        int priority,
        String sentence,
        String sentenceTemplateId,
        Map<String, String> parameters,
        List<DerivedNumber> derivedNumbers,
        List<Evidence> evidence,
        List<String> qualityNotes) {

    public Finding {
        parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
        derivedNumbers = List.copyOf(derivedNumbers);
        evidence = List.copyOf(evidence);
        qualityNotes = List.copyOf(qualityNotes);
    }

    /** A figure SRG computed. Supplied figures never appear here. */
    public record DerivedNumber(BigDecimal value, String unit, String formula, List<Evidence> operands) {
        public DerivedNumber {
            operands = List.copyOf(operands);
        }
    }

    /** Where a supplied figure came from. The pointer is empty when the adapter has no JSON path. */
    public record Evidence(
            String participantId,
            String participantName,
            String measureKey,
            String period,
            String property,
            String pointer) {}
}
