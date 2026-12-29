package org.ecosphere.srg;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Number text for charts. It uses the separators of the chosen number style, never writes a
 * nonzero figure as zero and never writes minus zero. The exact stored value stays in the tables'
 * source panels.
 */
final class ChartFormatting {
  private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);
  private static final BigDecimal COMPACT_FROM = BigDecimal.valueOf(10_000);
  private static final String[] SUFFIX = {"", "K", "M", "B"};

  private ChartFormatting() {}

  private static String write(BigDecimal v, DecimalFormat style, int decimals) {
    var f = (DecimalFormat) style.clone();
    f.setMinimumFractionDigits(0);
    f.setMaximumFractionDigits(Math.max(0, decimals));
    f.setRoundingMode(RoundingMode.HALF_UP);
    // DecimalFormat writes a rounded-away negative as "-0"; rounding first avoids that.
    var rounded = v.setScale(Math.max(0, decimals), RoundingMode.HALF_UP);
    return f.format(rounded.signum() == 0 ? BigDecimal.ZERO : rounded);
  }

  /** Decimals that keep {@code digits} significant digits of a number. */
  private static int decimals(BigDecimal v, int digits) {
    return v.signum() == 0 ? 0 : digits - (v.precision() - v.scale());
  }

  /**
   * A figure in the report's own style. When that style would turn a nonzero figure into zero, it
   * shows the first significant digits instead.
   */
  static String value(BigDecimal v, DecimalFormat style) {
    int decimals = style.getMaximumFractionDigits();
    if (v.signum() != 0 && v.setScale(decimals, RoundingMode.HALF_UP).signum() == 0)
      decimals = decimals(v, 2);
    return write(v, style, decimals);
  }

  /** A short label for a bar: at most four digits for large figures, small ones in full. */
  static String compact(BigDecimal v, DecimalFormat style) {
    if (v.abs().compareTo(COMPACT_FROM) < 0) return value(v, style);
    int unit = 0;
    var scaled = v;
    while (unit < SUFFIX.length - 1 && scaled.abs().compareTo(THOUSAND) >= 0) {
      scaled = scaled.movePointLeft(3);
      unit++;
    }
    if (unit < SUFFIX.length - 1
        && scaled.abs().round(new MathContext(4, RoundingMode.HALF_UP)).compareTo(THOUSAND) >= 0) {
      scaled = scaled.movePointLeft(3);
      unit++;
    }
    return write(scaled, style, Math.max(0, decimals(scaled, 4))) + SUFFIX[unit];
  }

  /** One axis: round tick positions that cover the figures, with exact and distinct labels. */
  record Axis(double min, double max, List<Tick> ticks) {
    record Tick(double at, String label) {}

    /** The share of the axis that lies below a value, from 0 to 1. */
    double share(double v) {
      return Math.max(0, Math.min(1, (v - min) / (max - min)));
    }

    int y(double v, int top, int height) {
      return (int) Math.round(top + (1 - share(v)) * height);
    }

    int x(double v, int left, int width) {
      return (int) Math.round(left + share(v) * width);
    }
  }

  /** An axis that always includes zero, so bar lengths can be compared. */
  static Axis axis(double low, double high, int ticks, DecimalFormat style) {
    double min = Math.min(0, low), max = Math.max(0, high);
    // Every figure is zero: one tick is all there is to say.
    if (!(max - min > 0) || !Double.isFinite(max - min))
      return new Axis(-1, 1, List.of(new Axis.Tick(0, "0")));
    var step = step((max - min) / ticks);
    long from = (long) Math.floor(min / step.doubleValue() + 1e-9);
    long to = (long) Math.ceil(max / step.doubleValue() - 1e-9);
    var out = new ArrayList<Axis.Tick>();
    var values = new ArrayList<BigDecimal>();
    for (long k = from; k <= to; k++) values.add(step.multiply(BigDecimal.valueOf(k)));
    var labels = labels(values, step, style);
    for (int i = 0; i < values.size(); i++)
      out.add(new Axis.Tick(values.get(i).doubleValue(), labels.get(i)));
    return new Axis(out.getFirst().at(), out.getLast().at(), List.copyOf(out));
  }

  /** 1, 2, 2.5 or 5 times a power of ten, at least as large as the rough step. */
  static BigDecimal step(double rough) {
    int power = (int) Math.floor(Math.log10(rough));
    for (String m : new String[] {"1", "2", "2.5", "5"}) {
      var step = new BigDecimal(m).scaleByPowerOfTen(power);
      if (rough <= step.doubleValue() * (1 + 1e-12)) return step;
    }
    return BigDecimal.TEN.scaleByPowerOfTen(power);
  }

  /** Writes ticks with one suffix and as many decimals as the step needs. */
  static List<String> labels(List<BigDecimal> ticks, BigDecimal step, DecimalFormat style) {
    var largest = ticks.stream().map(BigDecimal::abs).max(BigDecimal::compareTo).orElseThrow();
    int unit = 0;
    if (largest.compareTo(COMPACT_FROM) >= 0)
      while (unit < SUFFIX.length - 1 && largest.movePointLeft(3 * (unit + 1)).compareTo(BigDecimal.ONE) >= 0)
        unit++;
    int shift = 3 * unit;
    int decimals = Math.max(0, step.movePointLeft(shift).stripTrailingZeros().scale());
    String suffix = SUFFIX[unit];
    return ticks.stream()
        .map(t -> t.signum() == 0 ? "0" : write(t.movePointLeft(shift), style, decimals) + suffix)
        .toList();
  }

  static String withUnit(String value, String unit) {
    return unit == null || unit.isBlank() ? value : value + " " + unit;
  }
}
