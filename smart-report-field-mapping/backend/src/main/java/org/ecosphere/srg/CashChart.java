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

  /** Running balance per date, nominal and discounted, with the supplied gap below. */
  record Balance(
      String block,
      String title,
      String caption,
      String unit,
      String rate,
      List<Point> points,
      LocalDate payback,
      LocalDate discountedPayback)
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
      List<Series> series)
      implements CashChart {
    /** Values may contain null where a category has no result. */
    record Series(String name, List<BigDecimal> values) {}
  }

  /** One signed value per label. */
  record Bars(String block, String title, String caption, String unit, List<Bar> bars)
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
      BigDecimal irr)
      implements CashChart {
    record Point(BigDecimal rate, BigDecimal npv) {}
  }

  /** Which variant applies when, one lane per evaluation. */
  record Timeline(String block, String title, String caption, List<Lane> lanes)
      implements CashChart {
    record Lane(String name, List<Span> spans) {}

    record Span(String key, String variant, LocalDate start, LocalDate end) {}
  }
}
