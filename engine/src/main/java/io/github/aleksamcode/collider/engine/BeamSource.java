package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.random.RandomGenerator;

/** Creates particles: the first beam of a simulation, or particles injected later. */
public sealed interface BeamSource extends Serializable {

  List<Particle> create(int count, RandomGenerator rng);

  /** Energy and charge both drawn at random from [0, 1). */
  static BeamSource random() {
    return new Ranged(0.0, 1.0, 0.0, 1.0);
  }

  /** Every particle starts with the same energy and charge. */
  record Fixed(double energy, double charge) implements BeamSource {

    public Fixed {
      new Particle(energy, charge);
    }

    @Override
    public List<Particle> create(int count, RandomGenerator rng) {
      return new ArrayList<>(Collections.nCopies(count, new Particle(energy, charge)));
    }
  }

  /** Energy drawn from [minEnergy, maxEnergy) and charge from [minCharge, maxCharge). */
  record Ranged(double minEnergy, double maxEnergy, double minCharge, double maxCharge)
      implements BeamSource {

    public Ranged {
      Checks.atLeast("minEnergy", minEnergy, 0.0);
      Checks.atLeast("maxEnergy", maxEnergy, minEnergy);
      Checks.inRange("minCharge", minCharge, 0.0, 1.0);
      Checks.inRange("maxCharge", maxCharge, minCharge, 1.0);
    }

    @Override
    public List<Particle> create(int count, RandomGenerator rng) {
      List<Particle> particles = new ArrayList<>(count);
      for (int i = 0; i < count; i++) {
        particles.add(
            new Particle(
                minEnergy + rng.nextDouble() * (maxEnergy - minEnergy),
                minCharge + rng.nextDouble() * (maxCharge - minCharge)));
      }
      return particles;
    }
  }
}
