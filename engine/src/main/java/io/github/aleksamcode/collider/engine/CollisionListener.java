package io.github.aleksamcode.collider.engine;

/** Observes collisions as they happen. */
@FunctionalInterface
public interface CollisionListener {

  /** A listener that ignores every collision. */
  CollisionListener NONE = (crossing, outcome) -> {};

  /**
   * Called once for every collision.
   *
   * @param crossing the bunch crossing within the run, starting at 1
   * @param outcome the collision that just happened
   */
  void onCollision(int crossing, CollisionOutcome outcome);
}
