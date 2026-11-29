package io.github.aleksamcode.collider.engine;

import java.io.Serializable;

/**
 * A recorded example collision, kept for the event display.
 *
 * @param crossing the bunch crossing within the run, starting at 1
 * @param outcome the collision itself
 */
public record CollisionEvent(int crossing, CollisionOutcome outcome) implements Serializable {}
