package org.ecosphere.srg;

import java.util.concurrent.Callable;

/**
 * A time limit for the work before the PDF worker starts: reading, mapping, comparing, drawing and
 * laying out. Every one of those steps is already bounded by the size limits. The budget is the
 * second line of defence, so that an unusual file cannot keep one of the two report slots busy.
 *
 * <p>Long loops call {@link #check}. Outside {@link #run} there is no limit.
 */
final class WorkBudget {
  private static final ThreadLocal<Long> DEADLINE = new ThreadLocal<>();

  private WorkBudget() {}

  static <T> T run(int seconds, Callable<T> work) throws Exception {
    DEADLINE.set(System.nanoTime() + seconds * 1_000_000_000L);
    try {
      check();
      return work.call();
    } finally {
      DEADLINE.remove();
    }
  }

  static void check() {
    var deadline = DEADLINE.get();
    if (deadline != null && System.nanoTime() - deadline >= 0)
      throw new Problem(
          503,
          "WORK_TIMEOUT",
          "Preparing this report took too long. Choose fewer participants, tables or charts.");
    if (deadline != null && Thread.currentThread().isInterrupted())
      throw new Problem(503, "INTERRUPTED", "Report generation was interrupted.");
  }
}
