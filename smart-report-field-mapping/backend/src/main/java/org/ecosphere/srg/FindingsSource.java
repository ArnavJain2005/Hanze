package org.ecosphere.srg;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.ecosphere.srg.findings.FindingInput;

/**
 * Bridge from the filtered report view to the findings engine. It reads only the "metrics" block
 * of an already-filtered view, so it can never see a participant the user did not select. Values are taken as the
 * report shows them: a stored fraction of 0.08 is 8 %.
 */
public final class FindingsSource {

    private FindingsSource() {}

    public static FindingInput from(
            ReportView view, String locale, Map<String, FindingInput.Aggregation> aggregation) {
        var names = new LinkedHashMap<String, String>();
        for (var actor : view.actors()) names.put(actor.id(), actor.name());
        var groups = new LinkedHashMap<String, List<FindingInput.PointInput>>();
        var meta = new LinkedHashMap<String, String[]>();
        for (var table : view.blocks().getOrDefault("metrics", List.of())) {
            for (var row : table.rows()) {
                String measureKey = row.measureKey();
                for (var cell : row.cells()) {
                    // A missing figure is left out, so the completeness rule can report it.
                    var value = ChartData.shown(cell);
                    if (value == null) continue;
                    String unit = cell.unit();
                    String key = cell.element() + "\u0000" + measureKey + "\u0000" + unit;
                    groups.computeIfAbsent(key, k -> new ArrayList<>())
                            .add(
                                    new FindingInput.PointInput(
                                            cell.period(), value.toPlainString(), cell.element(), measureKey,
                                            cell.pointer()));
                    meta.putIfAbsent(
                            key,
                            new String[] {
                                label(row.label(), unit),
                                names.getOrDefault(cell.element(), cell.element()),
                                unit,
                                measureKey
                            });
                }
            }
        }
        var series = new ArrayList<FindingInput.SeriesInput>();
        groups.forEach(
                (key, points) -> {
                    var m = meta.get(key);
                    var aggregationFor =
                            aggregation.getOrDefault(m[3], FindingInput.Aggregation.NON_ADDITIVE);
                    series.add(
                            new FindingInput.SeriesInput(
                                    points.getFirst().sourceElement(),
                                    m[1],
                                    m[3],
                                    m[0],
                                    m[2],
                                    aggregationFor,
                                    points));
                });
        return new FindingInput(locale, series);
    }

    private static String label(String rowLabel, String unit) {
        String suffix = unit == null || unit.isBlank() ? "" : " (" + unit + ")";
        String label = rowLabel;
        if (!suffix.isEmpty() && label.endsWith(suffix)) label = label.substring(0, label.length() - suffix.length());
        return label.isBlank() ? "Reported value" : label;
    }
}
