package io.github.aleksamcode.collider.engine;

import java.util.Objects;
import java.util.random.RandomGenerator;

/** A {@link CollisionListener} that keeps a small uniform sample of the collisions it sees. */
public final class CollisionSampler implements CollisionListener {

  private final Reservoir<CollisionEvent> reservoir;
  private final RandomGenerator rng;

  public CollisionSampler(int capacity, RandomGenerator rng) {
    this.reservoir = new Reservoir<>(capacity);
    this.rng = Objects.requireNonNull(rng, "rng");
  }

  @Override
  public void onCollision(int crossing, CollisionOutcome outcome) {
    reservoir.add(new CollisionEvent(crossing, outcome), rng);
  }

  /** A copy of the sample taken so far, which can be merged with other samples. */
  public Reservoir<CollisionEvent> reservoir() {
    return reservoir.copy();
  }
}
