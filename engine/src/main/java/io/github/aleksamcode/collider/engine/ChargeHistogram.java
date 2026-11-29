package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.List;

/**
 * How many particles fall into each equally wide charge bin between 0 and 1.
 *
 * @param counts number of particles per bin, from the lowest charge to the highest
 */
public record ChargeHistogram(List<Long> counts) implements Serializable {

  public static final int DEFAULT_BINS = 20;

  public ChargeHistogram {
    counts = List.copyOf(counts);
    if (counts.isEmpty()) {
      throw new IllegalArgumentException("A histogram needs at least one bin");
    }
  }

  public int binCount() {
    return counts.size();
  }

  /** Total number of particles counted. */
  public long total() {
    return counts.stream().mapToLong(Long::longValue).sum();
  }

  /** Lower charge bound of bin {@code index}. */
  public double binStart(int index) {
    return (double) index / binCount();
  }

  /** The bin a charge belongs to. A charge of exactly 1 falls into the last bin. */
  public static int binOf(double charge, int binCount) {
    return Math.min((int) (charge * binCount), binCount - 1);
  }
}
