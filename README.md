<a href="https://www.flaticon.com/free-icon/reaction_9178179" target="_blank">
   <img width="150" align="right" src="./resources/reaction.png"></img>
</a>

# Spark Collider

[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](https://opensource.org/licenses/MIT)
[![Java 25](https://img.shields.io/badge/java-25-007396.svg)](https://openjdk.org/projects/jdk/25/)
[![Code style (Java): Google Java Style](https://img.shields.io/badge/code_style_java-google_java_style-4285F4.svg)](https://google.github.io/styleguide/javaguide.html)
![Tests](https://github.com/AleksaMCode/spark-collider/actions/workflows/tests.yml/badge.svg?branch=main)
![Security](https://github.com/AleksaMCode/spark-collider/actions/workflows/security.yml/badge.svg?branch=main)
[![Release](https://github.com/AleksaMCode/spark-collider/actions/workflows/release.yml/badge.svg?event=release)](https://github.com/AleksaMCode/spark-collider/actions/workflows/release.yml)
[![Version](https://img.shields.io/github/v/release/AleksaMCode/spark-collider?label=version)](https://github.com/AleksaMCode/spark-collider/releases/latest)
[![Renovate enabled](https://img.shields.io/badge/renovate-enabled-brightgreen.svg?logo=renovate)](https://developer.mend.io/github/AleksaMCode/spark-collider)
[![codecov](https://codecov.io/gh/AleksaMCode/spark-collider/branch/main/graph/badge.svg)](https://codecov.io/gh/AleksaMCode/spark-collider)

**Spark Collider** is a distributed [genetic algorithm](https://en.wikipedia.org/wiki/Genetic_algorithm) with a particle-physics theme, built on Apache Spark. It simulates a beam of particles, each with an energy and a charge. In every run the particles collide in pairs, and each collision releases energy that the two particles share according to their charge. When a run ends, the most energetic particles are the likeliest to be selected to seed the next one.

> [!NOTE]
> - Under the hood this is an evolutionary algorithm (selection, inheritance and mutation). The particle-physics language is a theme inspired by collider experiments such as those at CERN. It is not a physically accurate simulation.
> - This project is an upgrade of an older closed-source/private project, Agents simulation, written in 2019. That version modelled interacting agents with energy and aggressiveness on Spark's Java API. Spark Collider keeps the idea, renames it in particle-physics terms, corrects the scaling equation and reworks the implementation to process collisions in bulk.

## What it looks like

A simulation running in the web interface: the collisions of the beam, and the figures of every run as it completes.

![A simulation running in the web interface, with the collisions animated and the figures of the runs changing](resources/spark-collider-example.webp)

The graphs of a simulation after 1,327 runs: the energy and the mean charge of the beam over the runs, how many particles have each charge, a sample of the particles, and the charges over the runs with how the seeds of each run decayed.

![The graphs of a simulation: energy, mean charge, charges, a sample of particles, and charges over the runs](resources/spark-collider-example-graphs.png)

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

## Implementation

### Modules

| Module | Contents |
| --- | --- |
| `engine` | The simulation itself in plain Java, with no dependencies: particles, collisions, selection, decay, and a single-threaded runner that serves as the baseline. |
| `spark` | A runner that executes the same simulation on Apache Spark, reusing the engine's collision, selection and decay code. |
| `server` | Runs simulations on Spark one after another from a queue, and keeps their settings, status and run summaries in PostgreSQL and their snapshots in S3-compatible storage. Everything is done through its HTTP API. |
| `web` | The web interface, in React: a live list of the simulations by name, from which each can be stopped, continued, removed and copied into a new one, a form to create one that draws what the collision settings do as they are typed, and a live view of each with its charts, when its beam was last saved, a table of its runs that can be downloaded as CSV, a heat map of how its charges spread over the runs, an animated ring of its beam, its recorded collisions one at a time, and the means to stop, continue and remove it; and a comparison of up to four simulations, with the settings they differ in. On every screen a notice says when a simulation finished, failed or was interrupted. Talks to the server through its HTTP API and its event streams. |

A fifth module, `bench`, is not part of what runs: it measures how long a run takes on Spark, as described under [Benchmarks](#benchmarks).

Both runners follow the same fixed order for a run: bunch crossings, measuring the beam, selecting the seeds, and decay of the seeds into the next beam.

### Data model

A particle is a small serialisable record, not a nested Scala tuple:

```java
record Particle(double energy, double charge) implements Serializable {}

JavaRDD<Particle> beam;
```

> [!NOTE]
> Particles carry no id, because nothing in the algorithm looks one up.

### Collisions at scale

Processesing the whole beam in bulk:

1. **One shuffle per run.** At the start of each run, every particle is sent to a randomly chosen partition.
2. **Collisions inside partitions.** Each partition runs *all* bunch crossings of the run among its own particles, pairing them at random in every crossing.
3. **Mixing across runs.** Because the beam is redistributed before every run, particles meet different partners over time.

```java
collided = beam
    .mapPartitionsWithIndex(assignRandomPartition)   // key every particle with a random partition
    .partitionBy(new HashPartitioner(partitions))    // the one shuffle of the run
    .values()
    .mapPartitionsWithIndex(collidePartition)        // all bunch crossings, inside the partition
    .persist(StorageLevel.MEMORY_AND_DISK());
```

> [!NOTE]
> This reduces the number of shuffles from one per collision to one per run.

### Measuring a run

While it runs the bunch crossings, each partition also builds a small digest of its particles: statistics, a random sample of particles, a random sample of collisions, and the sum of its selection weights. The digests are the only thing sent to the driver, which merges them into the summary of the run. Their size does not depend on the size of the beam.

### Selection at scale

A selection strategy only gives each particle a weight. By default the weight is the particle's energy. The drawing is then done in two steps that together select in proportion to weight across the whole beam:

1. **Between partitions.** The driver knows the total weight of each partition from the digests. For every seed it draws a partition with probability proportional to those totals, which gives the number of seeds each partition supplies.
2. **Inside partitions.** Each partition draws its share of seeds in proportion to its particles' own weights, by binary search over their cumulative sums.

Because a weight depends on one particle only, the same strategy runs unchanged on the single-threaded runner and on Spark.

### Decay at scale

The selected seeds are collected to the driver and broadcast to every executor. Each partition then creates its part of the next beam from them, using the same decay code as the single-threaded runner.

### Lineage and caching

Every new beam is created from its broadcast seeds alone, never from the previous beam. Its lineage therefore has the same short length after any number of runs, and no checkpointing is needed. The beam is cached on the executors, and everything cached for a run is released as soon as the next beam exists.

### Reproducibility

Every random choice is derived from the simulation seed, with an independent stream for each run, step and partition. A shuffle delivers particles in no fixed order, so each partition sorts its particles before colliding them. The same configuration, seed and number of partitions therefore give exactly the same results on any cluster.

The two runners give close but not statistically identical results, for two reasons:

- **Pairing.** The single-threaded runner pairs particles across the whole beam in every crossing. The Spark runner pairs them within partitions, and a particle stays in the same partition for all crossings of a run.
- **Collision count.** With an odd number of particles, one particle collides twice in a crossing. The single-threaded runner applies that rule once, to the whole beam. The Spark runner applies it to every partition with an odd number of particles, so it can perform up to one extra collision per partition in each crossing. Partition sizes are random, so that number varies from run to run.

Both effects shrink as partitions grow, since the extra collisions are at most one per partition among all of that partition's collisions.

### Snapshots

A beam can be saved and loaded again, so a simulation can be continued later, or have particles injected into it, after the program that ran it has stopped.

A snapshot is a folder holding [Parquet](https://parquet.apache.org/) files with the particles and a small manifest file. The executors write and read their own parts, so the beam never passes through the driver. The location is a URI, such as `s3a://beams/simulation-12/run-50` for S3-compatible storage.

Each particle is saved with its partition and its position in that partition, and loading puts every particle back in the same place. A simulation continued from a snapshot therefore gives exactly the results it would have given without the interruption, provided it is continued with three things unchanged:

- **The configuration and the runner options it was started with.** Those two decide how many partitions the particles collide in, and that number has to stay the same. It is taken from the configured beam size, not from the size of the saved beam, so it does not change when particles have been injected.
- **The number of runs it had completed.** The random streams of a run depend on the run's number: a snapshot taken after two runs and continued as if none had completed would repeat run 1 instead of carrying on with run 3. A snapshot records this number in its manifest and returns it when loaded, so a runner created from a loaded snapshot continues with the right run without the caller keeping track of it.

Saving to a location that already holds a snapshot writes the new particles to a separate folder and then adds a new manifest file for them. Nothing that is already there is moved or changed. The current snapshot is the one with the newest manifest that was written completely, so a save that fails or is interrupted at any point leaves the previous snapshot in place. This holds on object storage and on ordinary file systems alike, since it does not depend on either replacing a file in one step.

> [!NOTE]
> Saving and loading are available as a component. Deciding when to take a snapshot belongs to the server, so a simulation is not yet saved automatically.

### Simulations on the server

The server is the Spark driver. It keeps one Spark session open and runs simulations on it, each through these statuses:

| Status | Meaning |
| --- | --- |
| `QUEUED` | Waiting for its turn. Simulations run in the order they were created. |
| `RUNNING` | Being run. After every run its summary is stored, with a sample of the beam for plotting. |
| `FINISHED` | Ran all the runs it was asked for. |
| `STOPPED` | Stopped on request. |
| `INTERRUPTED` | Was running when the server stopped. |
| `FAILED` | Ended by an error. What kind of error is stored with it, in general terms; the details are in the server log. It can be tried again from its last snapshot. |

- **Queue.** The queue is the set of simulations stored as `QUEUED`, so it survives a restart. One simulation runs at a time unless `SIMULATION_MAX_CONCURRENT` says otherwise.
- **Snapshots.** The beam is saved after every 10 runs (`SIMULATION_SNAPSHOT_EVERY_RUNS`), and whenever a simulation stops or finishes. Each simulation has one snapshot location, and a new snapshot replaces the previous one.
- **Stopping.** A running simulation finishes its current run and saves a snapshot before it stops, so it can always be continued.
- **Continuing.** A simulation that finished, was stopped, was interrupted or failed can be continued from its snapshot, optionally with a higher number of runs. The continued simulation gives the same results as one that was never interrupted.
- **Restarting the server.** Simulations that were running become `INTERRUPTED` and wait to be continued by hand. If the last snapshot is older than the last stored run, the runs after it are done again, with the same results.
- **Removing.** Removing a simulation also removes its run summaries and its snapshot. A simulation that is waiting or running has to be stopped first.

### API

The server is used through a JSON API over HTTP. It has no sign-in, so by default it only listens on the machine it runs on.

| Request | What it does |
| --- | --- |
| `POST /api/simulations` | Creates a simulation from its settings, under a name if it is given one, and puts it in the queue. |
| `GET /api/simulations` | Lists the simulations, the newest first, one page at a time: `?page=2&size=20&status=RUNNING`. |
| `GET /api/simulations/{id}` | Gives one simulation: its status, progress and settings. |
| `PUT /api/simulations/{id}/name` | Calls a simulation something else: `{"name": "k1 at 0.9"}`. Without a name, or with `null`, it has none afterwards. |
| `POST /api/simulations/{id}/stop` | Stops a simulation that is waiting or running. |
| `POST /api/simulations/{id}/resume` | Continues a simulation, optionally to a higher number of runs: `{"targetRuns": 200}`. |
| `DELETE /api/simulations/{id}` | Removes a simulation with its run summaries and snapshot. |
| `GET /api/simulations/{id}/runs` | Lists the figures of every completed run. |
| `GET /api/simulations/{id}/runs.csv` | Gives the same figures as a CSV file to download, with the counts of the charge histogram, one column for every bin. |
| `GET /api/simulations/{id}/runs/{run}` | Gives one run in full, with its sample of the beam and example collisions. |
| `GET /api/simulations/{id}/snapshot` | Says when the beam was last saved, and after which run: where the simulation would continue from. Where it is kept in storage is not told. |
| `GET /api/events` | A live stream of what happens to every simulation. |
| `GET /api/simulations/{id}/events` | A live stream of what happens to one simulation, including its runs and when its beam is saved. |
| `GET /openapi.json` | The OpenAPI description of the API. |
| `GET /docs` | A Swagger page that shows the description and lets every request be tried from the browser. |

A request to create a simulation has its settings in `spec`, and may give it a `name`. Each choice between strategies in the settings is an object with a `type` and only the values that type needs:

```json
{
  "name": "k1 at 0.5",
  "spec": {
    "beamSize": 100000,
    "numberOfSeeds": 20000,
    "runs": 100,
    "crossingsPerRun": 20,
    "decay": { "type": "FLUCTUATION", "fluctuationRate": 0.1 },
    "scaling": { "k1": 0.5, "k2": 0.5, "k3": 1.0, "c1": 15.0, "c2": 15.0, "collisionEnergy": 5.25 },
    "source": { "type": "RANGED", "minEnergy": 0.0, "maxEnergy": 1.0, "minCharge": 0.0, "maxCharge": 1.0 },
    "selection": "ENERGY",
    "seed": 42,
    "partitions": 8
  }
}
```

A name is optional, and can be given, changed or taken away later. It has at most 100 characters, the spaces around it are not kept, and two simulations may have the same one. It is not one of the settings: it says nothing about what a simulation works out.

`decay.type` is one of `IDENTICAL`, `FLUCTUATION`, `PAIR_PRODUCTION` and `MIXED`; the second and the last take a `fluctuationRate`. `source.type` is `FIXED` (with `energy` and `charge`) or `RANGED`.

> [!NOTE]
> `partitions` is the number of partitions the beam is split into on Spark. Particles only collide with particles in their own partition, so it is part of what makes a simulation reproducible, which is why it is kept with the simulation and not set for the server as a whole.

A request that cannot be carried out is answered with a status code and a body of the same shape every time. `problems` lists every value that is not allowed, so a form can mark all of them at once:

```json
{
  "status": 400,
  "message": "The request is not valid",
  "problems": [
    { "field": "spec.beamSize", "message": "must be greater than or equal to 2" },
    { "field": "spec.scaling.k1", "message": "must be less than or equal to 1" }
  ]
}
```

| Status | When |
| --- | --- |
| `400` | The request is malformed, or its values are not allowed. |
| `404` | There is no such simulation, run or snapshot. |
| `409` | The simulation is in a status that rules the request out, such as removing one that is running. |
| `500` | The server failed. The cause is in its log, not in the answer. |

#### Runs as CSV

The runs as CSV are for a spreadsheet or a script. The file has a line of column names and then a line for every completed run, in run order:

```
run,mean_charge,mean_energy,max_energy,total_energy,particle_count,decay_mode,duration_ms,completed_at,charge_bin_1,charge_bin_2,...
1,0.4987,0.5012,0.9998,50120.4,100000,FLUCTUATION,812,2026-12-01T10:00:03.120Z,9981,10023,...
```

Numbers are written in full with a point, and times as in the rest of the API. `duration_ms` and `completed_at` are empty for a run stored before they were measured. The answer asks to be saved as a file, called by the simulation's name and the start of its id, such as `k1-at-0-9-0a1b2c3d-runs.csv`. A simulation that is still running gives the runs it has completed so far.

```sh
curl -OJ http://localhost:8080/api/simulations/$ID/runs.csv
```

#### Live updates

The two event streams use server-sent events: the request stays open, and the server writes an event whenever something happens. A browser reads them with `EventSource`; nothing has to be asked for again.

| Event | Carries | Sent on |
| --- | --- | --- |
| `simulation` | The simulation, as `GET /api/simulations/{id}` gives it. | Both streams, whenever a simulation is created or its status or progress changes. |
| `run` | The figures of a run, as in the list of runs. | The stream of one simulation, for every run it completes. |
| `snapshot` | The latest snapshot, as `GET /api/simulations/{id}/snapshot` gives it: `{"run": 40, "particleCount": 100000, "savedAt": "..."}`. | The stream of one simulation, whenever its beam is saved. It comes after the `simulation` event with the progress of that run. |
| `removed` | The id of the simulation: `{"id": "..."}`. | Both streams, when a simulation is removed. |

- The stream of one simulation starts with a `simulation` event carrying the simulation as it is at that moment, so a page can open the stream and needs no separate request for the current status. It ends after `removed`.
- The stream of one simulation does not start with its latest snapshot. A page that shows it asks for it every time the stream is connected, the first time included: a snapshot saved while the stream was being connected is told of by no event.
- The stream of every simulation carries no `run` or `snapshot` events and has no starting event. A page that lists simulations opens the stream first and then asks for the list.
- A stream with nothing to report is sent a comment line every 15 seconds, which keeps proxies and browsers from closing it.
- A slow or vanished browser cannot hold up a simulation or another browser. Every stream has its own line of waiting news and its own thread writing it; whoever has news only adds it to the lines and goes on.
- A browser that stops reading is cut off once 1,000 items of news are waiting for it, so nothing piles up without limit. `EventSource` connects again by itself, and the stream then starts from the simulation as it is.

```js
const events = new EventSource(`/api/simulations/${id}/events`);
events.addEventListener("simulation", (e) => showStatus(JSON.parse(e.data)));
events.addEventListener("run", (e) => addRun(JSON.parse(e.data)));
```

With curl, the `Accept` header a browser sends has to be given by hand:

```sh
curl -N -H "Accept: text/event-stream" http://localhost:8080/api/events
```

The routes and the OpenAPI description are generated from the controllers while compiling, so the description cannot fall behind the code. When the server starts it completes the description with what the generator leaves out: the kinds of `decay` and `source` as a choice told apart by `type`, which values are always present, the two event streams, and an example request that the server accepts.

### Limits

- The seeds of a run pass through the driver, so `numberOfSeeds` particles must fit in its memory. The beam itself never does.
- Particles are assigned to partitions at random, so partition sizes vary. A partition with fewer than two particles could not collide, so the runner keeps the average at 100 particles or more, using fewer partitions for a small beam.

## Development

### Local services

`make up` starts the two services the server needs, with Docker Compose, and `make down` stops them. Their data is kept in Docker volumes.

`make purge CONFIRM=yes` removes everything Docker holds of this project: the containers, the images built here, and the volumes, and so every simulation and every saved beam. Without `CONFIRM=yes` it only says so and does nothing.

1. Copy `.env.example` to `.env` and change the passwords. `.env` is ignored by git.
2. Run `make up`.

| Service | What it holds | Where |
| --- | --- | --- |
| [PostgreSQL](https://www.postgresql.org/) | Simulations, their run summaries and snapshot records | `localhost:5432` |
| [Silo](https://github.com/pgsty/silo) | Beam snapshots | S3 API at `http://localhost:9000`, web console at `http://localhost:9001` |

### Running the server

1. Start the local services with `make up`.
2. Run `make run`. The server applies the database migrations, starts Spark and listens on `http://localhost:8080`.
3. Stop it with Ctrl+C. Simulations that are running pause after their current run and can be continued after the next start.

```sh
curl http://localhost:8080/api/simulations
```

The API can be explored and tried at `http://localhost:8080/docs`.

### Running everything in Docker

`make up-all` starts the local services, the server and the web interface in Docker, so nothing has to keep running in a terminal. It is meant for using the application. For work on the server or the web interface, `make run` and `make web` are quicker, because they need no image to be built.

1. Run `make up-all`. The first time, it builds the two images, which takes a few minutes.
2. Open the web interface at `http://localhost:3000`. The server itself is at `http://localhost:8080`.
3. Stop everything with `make down`.

| What | Where | Port set by |
| --- | --- | --- |
| Web interface | `http://localhost:3000` | `WEB_PORT` in `.env` |
| Server (API) | `http://localhost:8080` | `SERVER_PORT` in `.env` |

| | `make run` and `make web` | `make up-all` |
| --- | --- | --- |
| The server and the web interface run | from the source, in two terminals | in containers, in the background |
| Database and storage are reached at | `DB_URL` and `S3_ENDPOINT` in `.env` | `postgres` and `silo`, their names inside Compose |
| After a change to the code | the web interface updates by itself; the server is run again | run `make up-all` again, which rebuilds the images |

Use one or the other for the server, not both at once: they want the same port. Spark runs inside the server in both.

![The architecture with Spark inside the server: every particle is in the one JVM of the server, on its threads](resources/architecture-threads.svg)

#### On a Spark cluster

`make up-cluster` starts the same as `make up-all`, with a Spark cluster beside it that the server runs its simulations on: a master and two workers, each in a container of its own. The simulation is then really spread over several machines' worth of processes: the server is the driver, and the particles are with the executors on the workers.

![The architecture with a Spark cluster: the server is the driver, and the particles are with the executors on the workers](resources/architecture-cluster.svg)

1. Run `make up-cluster`. It is done once every worker is with the master, so the cluster can be used and checked straight away.
2. Use the web interface as before. The page of the Spark master, at `http://localhost:8081`, shows the workers and what runs on them.
3. Run `make cluster-check` to see that it works as it should.
4. Stop everything with `make down`. To go back to Spark inside the server, run `make up-all` after that.

| Setting in `.env` | Default | Meaning |
| --- | --- | --- |
| `SPARK_WORKERS` | `2` | How many workers there are. |
| `SPARK_WORKER_CORES` | `2` | How many cores each worker offers. |
| `SPARK_WORKER_MEMORY` | `2g` | How much memory each worker offers. |
| `SPARK_EXECUTOR_MEMORY` | `1g` | How much memory the server asks for on each worker; not more than a worker offers. |
| `SPARK_UI_PORT` | `8081` | The port of the page of the Spark master on this machine. |

`SPARK_MASTER` in `.env` is not used here: the server is told where the master is by `compose.cluster.yaml`, which `make up-cluster` adds to `compose.yaml`.

Master and workers run from the image of the server, started as Spark instead of as the server. Every jar of Spark is among those of the server, so they have the Spark the server is built with, the Java it is built for and the classes of the simulation, and there is no second image to keep in step.

`make cluster-check` runs three checks against the cluster that is running:

- The server has cores on workers that are alive, and so is not running Spark inside itself.
- A simulation gives the same results on the cluster as the same settings give on Spark inside one JVM, run by the check itself: everything every run reported, value for value.
- So does a simulation that is stopped and continued, whose beam the executors save to the storage and read back.

It finds the server and the Spark master on the ports `.env` gives them, `SERVER_PORT` and `SPARK_UI_PORT`. A cluster somewhere else is named on the command line: `make cluster-check CLUSTER_API_URL=http://host:8080 CLUSTER_SPARK_URL=http://host:8081`.

It is not part of `make test-all` or of the pipeline, which start no cluster.

> [!NOTE]
> On one machine the cluster is slower than Spark inside the server: it has the same cores, and every task and its result now cross a network between processes. It is there to show that the simulation runs distributed, and to measure it; the [benchmarks](#benchmarks) say by how much.

In the container, the web interface is served by [nginx](https://nginx.org/), which passes every request for `/api` on to the server, live event streams included. Neither container runs as root.

`make image` and `make web-image` only build the images, as `spark-collider-api:local` and `spark-collider-web:local`. Most of the size of the first is the AWS library that Spark uses to reach the storage.

### Published images

Every release publishes the two images to the GitHub Container Registry, so the application can be run without building anything:

| Image | What it is |
| --- | --- |
| `ghcr.io/aleksamcode/spark-collider-api` | The server. Started as Spark instead, the same image is a Spark master or worker. |
| `ghcr.io/aleksamcode/spark-collider-web` | The web interface, served by nginx. |

Each is tagged with the version of its release, such as `1.2.0`, and `latest` is the newest release that is not a pre-release. The two images of one release belong together.

`compose.release.yaml` runs them with the database and the storage. It needs nothing else of this repository:

1. Put `compose.release.yaml` in a folder, with a `.env` file beside it that sets `DB_USER`, `DB_PASSWORD`, `S3_ACCESS_KEY` and `S3_SECRET_KEY`. `.env.example` shows them.
2. Run `docker compose --file compose.release.yaml up --detach --wait`.
3. Open the web interface at `http://localhost:3000`.
4. Stop everything with `docker compose --file compose.release.yaml down`.

This always runs the database and the storage it brings with it: the server is told where they are by `compose.release.yaml`, so `DB_URL`, `S3_ENDPOINT` and `S3_REGION` in `.env` change nothing. Only these settings in `.env` are used:

| Setting in `.env` | Default | Meaning |
| --- | --- | --- |
| `SPARK_COLLIDER_VERSION` | `latest` | The release to run, such as `1.2.0`. |
| `DB_USER`, `DB_PASSWORD` | none | The user the database is created with and the server signs in as. |
| `DB_NAME` | `collider` | The name of the database. |
| `S3_ACCESS_KEY`, `S3_SECRET_KEY` | none | The key the storage is created with and the server signs in with. The secret needs at least 8 characters. |
| `S3_BUCKET` | `beams` | The bucket snapshots are kept in. It is created if it is not there. |
| `WEB_PORT` | `3000` | The port of the web interface on this machine. |
| `SERVER_PORT` | `8080` | The port of the server on this machine. Inside its container the server always listens on 8080. |
| `SPARK_MASTER`, `SIMULATION_MAX_CONCURRENT`, `SIMULATION_SNAPSHOT_EVERY_RUNS`, `SIMULATION_SAMPLE_SIZE` | those of the server | Passed on to the server; see [server settings](#server-settings). |

To run the images some other way, give the server the [settings](#server-settings) of a database and a bucket, and the web interface the address of the server in `API_URL`, such as `http://api:8080`.

The images are published by the Release workflow, when a release is published on GitHub. Its tag has to be a version, such as `v1.2.0`.

### Web interface

The web interface is in `web/`: React and TypeScript, built with Vite. It needs [Node.js](https://nodejs.org/) 26 and [pnpm](https://pnpm.io/).

1. Start the server, with `make run` or `make up-all`.
2. Run `make web-install` once, and then `make web`.
3. Open `http://localhost:5173`.

The development server passes every request for `/api` on to the server on `http://localhost:8080`, so the browser only ever talks to one address.

| Command | What it does |
| --- | --- |
| `make web` | Starts the web interface for development. |
| `make web-check` | Checks format, lint and types, and runs the tests. |
| `make web-build` | Builds the web interface into `web/dist`. |
| `make api-client` | Brings the client of the API up to date after the API changed. |

The code that talks to the API, in `web/src/api/generated`, is generated from `web/openapi.json`, the OpenAPI description the server serves. Both are committed, so the web interface is built without a running server. After a change to the API, run `make api-client` and commit the result; a test of the server fails until then.

### Tests

| Command | What it runs | Needs Docker |
| --- | --- | --- |
| `make test` | The unit tests of every module. | No |
| `make architecture` | The architecture rules. | No |
| `make integration-test` | The integration tests, against throwaway PostgreSQL and Silo containers. | Yes |
| `make cluster-check` | The checks of a Spark cluster, against the one `make up-cluster` started. | Yes |
| `make e2e` | The end-to-end tests: the web interface in a browser, against the whole stack started in throwaway containers. | Yes |
| `make test-all` | Every test: all of the above, and the tests of the web interface. | Yes |
| `make test-fresh` | The same as `make test-all`, but runs every test even if nothing has changed. | Yes |
| `make build` | Format check, lint, bug analysis, architecture rules and unit tests. | No |

Gradle skips tests whose code has not changed since they last passed. `make test-fresh` is the way to run them regardless.

> [!IMPORTANT]  
> `make e2e` (and so `make test-all`) needs `make web-install` once, and Playwright's browser: `pnpm --dir web exec playwright install chromium`. It builds the images of the server and the web interface from the code as it is and starts its own stack beside any other, with an empty database, so it takes a few minutes the first time. To run the end-to-end tests against a stack that is already running, as one started with `make up-all`, set `E2E_BASE_URL`, for example to `http://localhost:3000`.

### Benchmarks

`make bench` measures how long one run of a simulation takes, for beams from ten thousand to ten million particles, on 1, 2, 4 and 8 threads inside one JVM and on a Spark cluster of 1, 2 and 4 workers with 2 cores each. Everything runs in containers of its own, from the image of the server. It takes about half an hour and needs Docker.

![How much faster a run gets with more cores, for each size of beam](resources/bench_results.svg)

The median time of one run, and how many times faster that is than on 1 thread:

| Particles | 1 thread | 8 threads | 4 workers (8 cores) |
| ---: | ---: | ---: | ---: |
| 1,000,000 | 4.2 s | 0.66 s (6.3×) | 0.83 s (5.1×) |
| 10,000,000 | 60 s | 6.8 s (8.9×) | 7.4 s (8.2×) |

> [!NOTE]
> Measured on 2 December 2026 in Docker Desktop on Windows, with Java 25 and Spark 4.3.

- Large beams gain from every core. Small ones do not: with ten thousand particles a run is mostly Spark starting its jobs, and nothing is gained after 2 threads.
- All workers are on one machine and share its cores, so the cluster shows what distributing the work costs, not what more machines would add. On the same 8 cores it takes 9% longer than threads with ten million particles, and 25% longer with a million.
- The cases also differ in their partitions, two for every core, which is why a speed-up can be above the number of cores.

Every measurement, the method, what the numbers do not say and the settings of `make bench` are in [`bench/README.md`](bench/README.md).

### Security checks

The Security workflow runs three checks on every pull request, on `main`, and once a week.

| Check | What it looks for | Run it locally |
| --- | --- | --- |
| [OSV-Scanner](https://google.github.io/osv-scanner/) | Known vulnerabilities in the libraries the project uses. | `make audit` |
| [Gitleaks](https://github.com/gitleaks/gitleaks) | Passwords, keys and tokens in any commit. | `make secrets` |
| [CodeQL](https://codeql.github.com/) | Places in our own code where input from outside can do harm. | Only in the workflow |

The first two fail the workflow when they find something. CodeQL reports to the Security tab of the repository, where each finding is fixed or dismissed.

> [!IMPORTANT]
> A secret that was pushed has to be replaced, even after the commit that held it is gone: it may have been copied in the meantime. Run `make secrets` before pushing.

### Database

The tables are created and changed by migrations in `server/src/main/resources/db/migration`. The Java classes used to query the tables are generated from the migrations and committed, so building needs no database.

To change the schema:

1. Run `make migration name=add_simulation_name`. It creates the next numbered file, such as `V3__add_simulation_name.sql`, for you to fill with SQL. Do not edit a migration that has already been applied to a database you want to keep.
2. Run `make jooq` to regenerate the Java classes. That needs Docker.
3. Run `make integration-test`.
4. Commit the migration and the regenerated classes together.

The server applies the migrations it has not applied yet whenever it connects. `make migrate` does the same without starting the server, on the database in `.env`.

### Server settings

The server reads its settings from environment variables, or from a `.env` file in the directory it runs in. `.env.example` lists them all.

| Variable | Default | Meaning |
| --- | --- | --- |
| `SERVER_HOST` | `127.0.0.1` | The address the server listens on. The default accepts requests from this machine only. |
| `SERVER_PORT` | `8080` | The port the server listens on. |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | none | The PostgreSQL database. |
| `S3_BUCKET`, `S3_ACCESS_KEY`, `S3_SECRET_KEY` | none | The bucket snapshots are kept in, and the key to sign in with. |
| `S3_ENDPOINT` | Amazon S3 | The address of the storage, such as `http://localhost:9000` for the local Silo. The connection is encrypted unless the address starts with `http:`. |
| `S3_REGION` | `us-east-1` | The region of the bucket. |
| `SPARK_MASTER` | `local[*]` | Where Spark runs: inside the server on every core, or on a cluster such as `spark://host:7077`. `make up-cluster` starts one, and sets this by itself. |
| `SIMULATION_MAX_CONCURRENT` | `1` | How many simulations run at the same time. |
| `SIMULATION_SNAPSHOT_EVERY_RUNS` | `10` | How many runs pass between snapshots. |
| `SIMULATION_SAMPLE_SIZE` | `500` | How many particles each run summary keeps for plotting. |

### Local storage

Snapshots are stored in S3-compatible object storage. For development this is [Silo](https://github.com/pgsty/silo), a maintained fork of MinIO, run with Docker Compose.

1. Copy `.env.example` to `.env` and change the credentials. `.env` is ignored by git.
2. Run `make up`. This starts the storage and creates the snapshot bucket.
3. The S3 API is then at `http://localhost:9000` and the web console at `http://localhost:9001`.

`make down` stops the storage. Its data is kept in a Docker volume.
