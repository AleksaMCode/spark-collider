<a href="https://www.flaticon.com/free-icon/reaction_9178179" target="_blank">
   <img width="150" align="right" src="./resources/reaction.png"></img>
</a>

# Spark Collider

[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](https://opensource.org/licenses/MIT)
[![Java 25](https://img.shields.io/badge/java-25-007396.svg)](https://openjdk.org/projects/jdk/25/)
[![Code style (Java): Google Java Style](https://img.shields.io/badge/code_style_java-google_java_style-4285F4.svg)](https://google.github.io/styleguide/javaguide.html)
![Tests](https://github.com/AleksaMCode/spark-collider/actions/workflows/tests.yml/badge.svg?branch=main)
[![codecov](https://codecov.io/gh/AleksaMCode/spark-collider/branch/main/graph/badge.svg)](https://codecov.io/gh/AleksaMCode/spark-collider)

**Spark Collider** is a distributed [genetic algorithm](https://en.wikipedia.org/wiki/Genetic_algorithm) with a particle-physics theme, built on Apache Spark. It simulates a beam of particles, each with an energy and a charge. In every run the particles collide in pairs, and each collision releases energy that the two particles share according to their charge. When a run ends, the most energetic particles are the likeliest to be selected to seed the next one.

> [!NOTE]
> - Under the hood this is an evolutionary algorithm (selection, inheritance and mutation). The particle-physics language is a theme inspired by collider experiments such as those at CERN. It is not a physically accurate simulation.
> - This project is an upgrade of an older closed-source/private project, Agents simulation, written in 2019. That version modelled interacting agents with energy and aggressiveness on Spark's Java API. Spark Collider keeps the idea, renames it in particle-physics terms, corrects the scaling equation and reworks the implementation to process collisions in bulk.

## Particles

At the start of a simulation, each particle receives pseudo-random values for energy and charge.

| Property | Description |
| --- | --- |
| Energy | A value in $[0, +∞)$, bounded by the maximum value of `double`. The higher a particle's energy, the greater its chance of being selected at the end of a run. Energy increases with each collision. |
| Charge | A value in $[0, 1]$. It determines how the energy released in a collision is split between the two particles. A high charge claims a larger share, but is also penalised more heavily (see the scaling equation). |
| Selection probability | The cumulative probability of a particle being selected, computed from the energies of all particles in the beam. Normalised probabilities always sum to $1$. |


## Runs and bunch crossings

Each run consists of `crossingsPerRun` bunch crossings. In each bunch crossing, particles are paired at random and every particle collides. If the beam has an odd number of particles, one randomly chosen particle collides twice. A run ends when all bunch crossings are complete. At the end of each run, `numberOfSeeds` particles are selected, and their quantum numbers are used to create the beam for the next run.


## Collisions

Every collision releases a constant amount of energy, $E_{\mathrm{collision}}$. It is first split between the two particles in proportion to their charge:

```math
\mathrm{split}_i = E_{\mathrm{collision}} \cdot \frac{q_i}{q_1 + q_2}
```

If both particles have zero charge, the energy is split $50/50$ to avoid dividing by zero.

Each share is then multiplied by a scaling factor before it is added to the particle's energy.

### Scaling equation

```math
\mathrm{scale}_i = 1 - \Big[\, k_1 \, \sigma\big(c_1 (q_i - k_2)\big) + (1 - k_1) \, \sigma\big(c_2 (q_1 + q_2 - k_3)\big) \Big]
```

```math
\sigma(x) = \frac{1}{1 + e^{-x}}
```

- **First term, the individual penalty.** The more highly charged this particle is (above the threshold $k_2$), the more of its share it loses.
- **Second term, the collision penalty.** If the pair's combined charge is high (above $k_3$), the share of each particle is reduced, like two strongly charged particles colliding violently.
- $k_1$ ($0$ to $1$) balances the two penalties.
- $c_1$, $c_2$ control how sharply each sigmoid switches on.
- Because the bracket is a weighted average of two sigmoids, it always lies between $0$ and $1$. The scaling factor is therefore always between $0$ and $1$, so energy can never decrease.

This creates a trade-off similar to the [hawk–dove game](https://en.wikipedia.org/wiki/Chicken_(game)): highly charged particles claim more energy but lose more of it to the penalties. A stable mix of charges can therefore emerge, instead of maximum charge always winning.

## Decay (reproduction)

Seed particles are chosen at random, with probability proportional to their energy, using cumulative probabilities. Selection is done *with replacement*, so a highly energetic particle can seed more than once and selection stays truly proportional to energy.

| Mode | Description |
| --- | --- |
| Identical decay | The seed particle decays into two identical particles with the same energy and charge. |
| Decay with fluctuation | The seed particle decays into two particles. With probability `fluctuationRate`, one quantum number (energy or charge, chosen at random) fluctuates to a new value within its allowed range. |
| Pair production | Two seed particles are combined, and the new particles receive a random mix of their quantum numbers. |
| Mixed | For each new run, one of the three modes above is chosen at random. |

## Selection probability

Total energy is computed once per run. Each particle's normalised energy is its energy divided by the total, so all normalised values sum to $1$. The cumulative probability is the running sum of normalised energies. A uniform random number between $0$ and $1$ then picks the particle whose cumulative range contains it.

| Particle | Energy | Normalised | Cumulative |
| --- | --- | --- | --- |
| 0 | 0.1 | 0.04 | 0.04 |
| 1 | 0.5 | 0.20 | 0.24 |
| 2 | 0.7 | 0.28 | 0.52 |
| 3 | 0.3 | 0.12 | 0.64 |
| 4 | 0.9 | 0.36 | 1.00 |

A random value of $0.30$ lies between $0.24$ and $0.52$, so particle $2$ is selected. Energies themselves are never modified by normalisation.

> [!NOTE]
> If every particle in the beam has zero energy, the total is zero and there is nothing to normalise by. In that case every particle is equally likely to be selected. A particle with zero energy is otherwise never selected.
