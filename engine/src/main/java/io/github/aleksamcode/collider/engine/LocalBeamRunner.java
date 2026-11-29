package io.github.aleksamcode.collider.engine;

import java.util.Arrays;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Runs a simulation on a single thread with the whole beam in memory. It is the baseline the
 * distributed runner is measured against, and it is not thread-safe.
 */
public final class LocalBeamRunner extends AbstractBeamRunner {

  private Particle[] beam;
  private List<CollisionEvent> lastCollisions = List.of();

  /** Starts a new simulation with a beam created by the configured source. */
  public LocalBeamRunner(SimulationConfig config, SummaryOptions options) {
    super(config, options, 0);
    this.beam =
        config.source().create(config.beamSize(), rng(0, STREAM_SOURCE)).toArray(Particle[]::new);
  }

  public LocalBeamRunner(SimulationConfig config) {
    this(config, SummaryOptions.defaults());
  }

  /** Continues a simulation from a saved beam. */
  public LocalBeamRunner(
      SimulationConfig config, SummaryOptions options, List<Particle> beam, int completedRuns) {
    super(config, options, completedRuns);
    if (beam.size() < 2) {
      throw new IllegalArgumentException("A beam needs at least 2 particles");
    }
    this.beam = beam.toArray(Particle[]::new);
  }

  @Override
  protected void runCrossings(int run) {
    CollisionSampler sampler =
        new CollisionSampler(options.exampleCollisions(), rng(run, STREAM_SAMPLING));
    BunchCrossing.run(
        beam, config.crossingsPerRun(), config.scaling(), rng(run, STREAM_CROSSINGS), sampler);
    lastCollisions = sampler.reservoir().items();
  }

  @Override
  protected BeamReport measure(int run) {
    RunStatistics statistics = new RunStatistics(options.histogramBins());
    Reservoir<Particle> sample = new Reservoir<>(options.sampleSize());
    // A different stream from the collision sampler, which uses the same key during crossings.
    RandomGenerator rng = Rng.forStream(config.seed(), run, STREAM_SAMPLING, 1);
    for (Particle particle : beam) {
      statistics.add(particle);
      sample.add(particle, rng);
    }
    return new BeamReport(statistics, sample.items(), lastCollisions);
  }

  @Override
  protected List<Particle> selectSeeds(int run) {
    return WeightedSelection.draw(
        Arrays.asList(beam),
        config.selectionWeight(),
        config.numberOfSeeds(),
        rng(run, STREAM_SELECTION));
  }

  @Override
  protected void replaceBeam(int run, List<Particle> seeds, Decay decay) {
    beam = decay.decay(seeds, beam.length, rng(run, STREAM_DECAY)).toArray(Particle[]::new);
  }

  @Override
  public long beamSize() {
    return beam.length;
  }

  @Override
  public List<Particle> snapshot() {
    return List.of(beam);
  }

  @Override
  public void inject(List<Particle> particles) {
    Particle[] grown = Arrays.copyOf(beam, beam.length + particles.size());
    for (int i = 0; i < particles.size(); i++) {
      grown[beam.length + i] = particles.get(i);
    }
    beam = grown;
  }
}
