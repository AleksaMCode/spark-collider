package io.github.aleksamcode.collider.server.simulation;

import java.util.List;
import java.util.Objects;

/**
 * One page of the simulations: the list cut into pieces of equal size, of which this is one.
 *
 * @param items the simulations on this page, the newest first; fewer than {@code size} on the last
 *     page, and none on a page after the last
 * @param page the number of this page, starting at 1
 * @param size how many simulations a page holds
 * @param total how many simulations there are on all pages together
 */
public record SimulationPage(List<Simulation> items, int page, int size, long total) {

  /** Checks the values. */
  public SimulationPage {
    items = List.copyOf(Objects.requireNonNull(items, "items"));
    if (page < 1) {
      throw new IllegalArgumentException("page must be at least 1 but was " + page);
    }
    if (size < 1) {
      throw new IllegalArgumentException("size must be at least 1 but was " + size);
    }
    if (total < 0) {
      throw new IllegalArgumentException("total must not be negative but was " + total);
    }
  }

  /** How many pages there are; 0 when there are no simulations. */
  public int pages() {
    return (int) ((total + size - 1) / size);
  }
}
