package io.github.aleksamcode.collider.engine;

/** The ways a seed particle can decay into the particles of the next run. */
public enum DecayMode {
  IDENTICAL(1),
  FLUCTUATION(2),
  PAIR_PRODUCTION(3),
  MIXED(-1);

  private final int code;

  DecayMode(int code) {
    this.code = code;
  }

  /** The numeric code used on the command line: 1, 2, 3, or -1 for mixed. */
  public int code() {
    return code;
  }

  public static DecayMode fromCode(int code) {
    for (DecayMode mode : values()) {
      if (mode.code == code) {
        return mode;
      }
    }
    throw new IllegalArgumentException("Unknown decay mode " + code + " (expected 1, 2, 3 or -1)");
  }

  /**
   * Creates the decay strategy for this mode.
   *
   * @param fluctuationRate only used by {@link #FLUCTUATION} and {@link #MIXED}
   */
  public Decay createDecay(double fluctuationRate) {
    return switch (this) {
      case IDENTICAL -> new IdenticalDecay();
      case FLUCTUATION -> new FluctuationDecay(fluctuationRate);
      case PAIR_PRODUCTION -> new PairProduction();
      case MIXED -> new MixedDecay(fluctuationRate);
    };
  }
}
