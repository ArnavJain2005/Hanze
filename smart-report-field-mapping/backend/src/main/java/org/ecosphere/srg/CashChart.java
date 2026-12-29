package org.ecosphere.srg;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Chart data copied from the file, tied to the report section that shows the same figures. A null
 * number or date means the file supplies none.
 */
sealed interface CashChart {
  String block();

  String title();

  String caption();

  /** The figures the chart plots, for its source references. */
  List<Cell> cells();

  /** The plotted figures that a table must show before the chart may appear. */
  default List<Cell> tableCells() {
    return cells();
  }

  /** Running balance per date, nominal and discounted, with the supplied gap below. */
  record Balance(
      String block,
      String title,
      String caption,
      String unit,
      String rate,
      List<Point> points,
      LocalDate payback,
      LocalDate discountedPayback,
      List<Cell> cells)
      implements CashChart {
    record Point(LocalDate date, BigDecimal nominal, BigDecimal discounted, BigDecimal gap) {}
  }

  /** Several measures side by side for each category. */
  record Groups(
      String block,
      String title,
      String caption,
      String unit,
      List<String> categories,
      List<Series> series,
      List<Cell> cells)
      implements CashChart {
    /** Values may contain null where a category has no result. */
    record Series(String name, List<BigDecimal> values) {}
  }

  /** One signed value per label. */
  record Bars(String block, String title, String caption, String unit, List<Bar> bars, List<Cell> cells)
      implements CashChart {
    record Bar(String label, BigDecimal value) {}
  }

  /** Net present value against interest rate. */
  record Profile(
      String block,
      String title,
      String caption,
      String unit,
      List<Point> points,
      Point chosen,
      BigDecimal irr,
      List<Cell> cells,
      Cell curve)
      implements CashChart {
    @Override
    public List<Cell> tableCells() {
      return cells.stream().filter(c -> c != curve).toList();
    }

    /** How the supplied break-even rate relates to the supplied points of the curve. */
    enum BreakEven {
      NONE,
      /** Neighbouring points lie on both sides of zero around this rate. */
      CROSSES,
      /** The rate is inside the range, but the points around it do not show a crossing. */
      NOT_SHOWN,
      OUTSIDE
    }

    BreakEven breakEven() {
      return breakEven(points, irr);
    }

    static BreakEven breakEven(List<Point> points, BigDecimal irr) {
      if (irr == null) return BreakEven.NONE;
      if (irr.compareTo(points.getFirst().rate()) < 0 || irr.compareTo(points.getLast().rate()) > 0)
        return BreakEven.OUTSIDE;
      Point before = null, after = null;
      for (var p : points) {
        if (p.rate().compareTo(irr) <= 0) before = p;
        if (after == null && p.rate().compareTo(irr) >= 0) after = p;
      }
      return before.npv().signum() * after.npv().signum() <= 0
          ? BreakEven.CROSSES
          : BreakEven.NOT_SHOWN;
    }

    record Point(BigDecimal rate, BigDecimal npv) {}
  }

  /** Which variant applies when, one lane per evaluation. */
  record Timeline(String block, String title, String caption, List<Lane> lanes, List<Cell> cells)
      implements CashChart {
    record Lane(String name, List<Span> spans) {}

    record Span(String key, String variant, LocalDate start, LocalDate end) {}
  }
}
