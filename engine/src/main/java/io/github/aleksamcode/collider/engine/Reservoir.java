package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * A uniform random sample of fixed maximum size taken from a stream of unknown length (reservoir
 * sampling). Every item offered has the same chance of ending up in the sample.
 *
 * <p>Two reservoirs can be merged, so samples can be taken per partition and then combined.
 */
public final class Reservoir<T> implements Serializable {

  private static final long serialVersionUID = 1L;

  private final int capacity;
  private final List<T> items;
  private long seen;

  public Reservoir(int capacity) {
    this.capacity = Checks.atLeast("capacity", capacity, 0);
    this.items = new ArrayList<>(Math.min(capacity, 1024));
  }

  public void add(T item, RandomGenerator rng) {
    seen++;
    if (items.size() < capacity) {
      items.add(item);
    } else if (capacity > 0) {
      long slot = rng.nextLong(seen);
      if (slot < capacity) {
        items.set((int) slot, item);
      }
    }
  }

  /**
   * Returns a new reservoir that is a uniform sample of everything offered to either reservoir.
   * Neither input is modified.
   */
  public Reservoir<T> merge(Reservoir<T> other, RandomGenerator rng) {
    if (other.capacity != capacity) {
      throw new IllegalArgumentException("Cannot merge reservoirs of different capacity");
    }
    List<T> mine = new ArrayList<>(items);
    List<T> theirs = new ArrayList<>(other.items);
    Collections.shuffle(mine, rng);
    Collections.shuffle(theirs, rng);

    Reservoir<T> merged = new Reservoir<>(capacity);
    long mineLeft = seen;
    long theirsLeft = other.seen;
    while (merged.items.size() < capacity && !(mine.isEmpty() && theirs.isEmpty())) {
      // Take from each side in proportion to how many items it still stands for.
      boolean takeMine =
          theirs.isEmpty() || (!mine.isEmpty() && rng.nextLong(mineLeft + theirsLeft) < mineLeft);
      if (takeMine) {
        merged.items.add(mine.removeLast());
        mineLeft--;
      } else {
        merged.items.add(theirs.removeLast());
        theirsLeft--;
      }
    }
    merged.seen = seen + other.seen;
    return merged;
  }

  /** An independent copy of this reservoir. */
  public Reservoir<T> copy() {
    Reservoir<T> copy = new Reservoir<>(capacity);
    copy.items.addAll(items);
    copy.seen = seen;
    return copy;
  }

  /** The current sample, as an unmodifiable copy. */
  public List<T> items() {
    return List.copyOf(items);
  }

  /** How many items have been offered in total. */
  public long seen() {
    return seen;
  }

  public int capacity() {
    return capacity;
  }
}
