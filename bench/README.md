# Benchmarks

How long one run of a simulation takes, for beams from ten thousand to ten million particles, as Spark is given more to work with: 1, 2, 4 and 8 threads inside one JVM, and a cluster of 1, 2 and 4 workers.

## Results of 2 December 2026

Measured in Docker Desktop 28.3.3 on Windows, which gave the containers 32 processors and 47 GB of memory, with Java 25.0.5 and Spark 4.3.0.

### Time of one run

The median of the timed runs in milliseconds, with the fastest and the slowest of them in brackets.

| Particles | 1 thread | 2 threads | 4 threads | 8 threads | 1 worker (2 cores) | 2 workers (4 cores) | 4 workers (8 cores) |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 10,000 | 192 (150–233) | 85.8 (78.4–103) | 71.6 (69.3–91.8) | 83.1 (70.5–185) | 235 (211–324) | 292 (215–346) | 330 (271–392) |
| 100,000 | 425 (324–463) | 218 (198–590) | 151 (132–164) | 134 (106–155) | 299 (287–327) | 270 (262–372) | 488 (326–521) |
| 1,000,000 | 4,206 (3,872–5,625) | 1,980 (1,825–2,304) | 1,091 (1,012–1,102) | 664 (650–678) | 1,832 (1,813–1,966) | 1,125 (1,051–1,283) | 831 (736–982) |
| 10,000,000 | 60,481 (52,851–64,037) | 20,654 (20,560–21,063) | 11,287 (10,999–12,330) | 6,773 (6,563–6,880) | 21,067 (20,629–21,700) | 12,255 (11,631–12,339) | 7,368 (7,063–7,668) |

### Speed-up

How many times faster a run is than on 1 thread with the same beam, by the medians. Below 1 it is slower.

| Particles | 1 thread | 2 threads | 4 threads | 8 threads | 1 worker (2 cores) | 2 workers (4 cores) | 4 workers (8 cores) |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 10,000 | 1.0× | 2.2× | 2.7× | 2.3× | 0.82× | 0.66× | 0.58× |
| 100,000 | 1.0× | 2.0× | 2.8× | 3.2× | 1.4× | 1.6× | 0.87× |
| 1,000,000 | 1.0× | 2.1× | 3.9× | 6.3× | 2.3× | 3.7× | 5.1× |
| 10,000,000 | 1.0× | 2.9× | 5.4× | 8.9× | 2.9× | 4.9× | 8.2× |

### What they show

- **Large beams gain from every core.** A run of ten million particles takes a minute on 1 thread and 6.8 seconds on 8, and a run of a million goes from 4.2 seconds to 0.66.
- **Small beams do not.** With ten thousand particles a run is mostly Spark starting its jobs, which more cores do not shorten: nothing is gained after 2 threads, and with a hundred thousand little after 4.
- **The cluster costs something on the same cores, and less the larger the beam.** On 8 cores, 4 workers take 9% longer than 8 threads with ten million particles, and 25% longer with a million. With ten thousand every cluster is slower than a single thread.
- **A speed-up above the number of cores is not the cores alone.** 2 threads are 2.9 times faster than 1 with ten million particles. The cases also differ in their partitions, two for every core, so on 1 thread the beam is in 2 partitions of five million particles and on 8 threads in 16 of 625,000. The likely reason is that partitions that large are slower for every particle in them, within 6 GB of memory. That was not measured by itself.

## What is measured

The time of one run, from the driver asking for it to the next beam being ready: its bunch crossings, measuring the beam, selecting the seeds, and their decay into the next beam. It is taken by the benchmark program itself, around the same call the server makes for every run.

| | |
| --- | --- |
| Beam | 10,000, 100,000, 1,000,000 and 10,000,000 particles, created at random. |
| Run | 20 bunch crossings; one particle in ten seeds the next beam; decay, selection and scaling as a new simulation has them. |
| Seed | The same for every case, so every case with the same beam and partitions does the same work. |
| Partitions | Two for every core. |
| Threads | Spark inside the JVM of the benchmark program (`local[N]`), with 6 GB of memory. |
| Workers | A Spark cluster of its own: a master, and workers that each offer 2 cores and run one executor with 6 GB. The benchmark program is the driver, in a container of its own. |
| Runs | Of every case the first 3 runs are thrown away and the next 5 are timed. |

Every case is a simulation of its own. Every number of threads gets a new Spark, and every number of workers a new cluster. A case on workers is only measured once the executors on all of its cores are with the driver; if they are not there within half a minute, the measurement fails instead of timing fewer cores than it says. Nothing is saved while a simulation runs: no snapshots, no database.

The first runs are thrown away because they are slower for reasons that have nothing to do with the simulation: the beam is created in them, and the JVMs are still compiling the code they run. Of the timed runs the tables give the median, the one in the middle, which a single slow run does not move, and the fastest and the slowest beside it.

Everything runs in containers, from the image of the server: the threads as well as the workers. So both are measured in the same place, on the Spark, the Java and the simulation the server is built with, and their numbers can be compared.

## What the numbers do not say

- **All workers are on one machine.** They share its cores, its memory and its cache with each other and with the driver, and the network between them is inside the machine. The columns of the workers show what distributing the work costs. They do not show what more machines would add.
- **More workers have more memory.** Each executor has 6 GB, so 4 workers have 24 GB between them where 8 threads have 6 GB.
- **One machine, one day.** The times belong to the machine, with whatever else it was doing. The processor runs a single busy core faster than eight, which makes 1 thread look better and every speed-up a little worse than the cores alone would.
- **Five runs are few.** They are enough to see a difference of two times, not one of a tenth. With the smallest beam a run is a few hundred milliseconds of Spark starting jobs, and its times vary most.

## Running them

```
make bench
```

It builds the image of the server, starts the containers, measures, and stops them again. It takes about half an hour, and the machine should be left alone meanwhile. It needs Docker with 8 cores and about 30 GB of memory. Nothing else has to be running, and nothing that is running is touched: the containers are a Compose project of their own, `collider-bench`, with no port on the machine.

The results go to `bench/results`, in a folder named after the day:

| File | Contents |
| --- | --- |
| `results.csv` | A line for every timed run: what it ran on, the beam, and its time in milliseconds. |
| `environment.json` | The processor, memory and versions it ran on, the commit, and the settings. |
| `summary.md` | The tables of medians and speed-ups, made from `results.csv`. |
| `chart.svg` | The picture of the speed-ups, made from `results.csv`. |

A second measurement on the same day replaces the first, once all of it is done: one that fails leaves the folder as it was. Results that are worth keeping are committed.

`make bench-report` writes `summary.md` and `chart.svg` again from the `results.csv` of the newest folder, without measuring anything. That is the way to bring old results up to date after the tables or the picture were changed.

A smaller or different measurement is asked for with settings of Gradle, given in `BENCH`:

```
make bench BENCH="-PbenchBeamSizes=10000,100000 -PbenchWorkers=2"
```

| Setting | Default | Meaning |
| --- | --- | --- |
| `benchBeamSizes` | `10000,100000,1000000,10000000` | The sizes of beam. |
| `benchThreads` | `1,2,4,8` | The numbers of threads. Empty for none. |
| `benchWorkers` | `1,2,4` | The numbers of workers. Empty for none. |
| `benchWorkerCores` | `2` | The cores each worker offers. |
| `benchDriverMemory` | `6g` | The memory of the benchmark program, which in the cases of the threads holds the beam. |
| `benchExecutorMemory` | `6g` | The memory of each worker's executor. |
| `benchWarmUpRuns` | `3` | The runs of every case that are thrown away. |
| `benchTimedRuns` | `5` | The runs of every case that are timed. |
| `benchDate` | today | The name of the folder of results. For `make bench-report`, the folder to write again. |
| `benchSkipImage` | not set | Set to anything, the image of the server is used as it is and not built first. |

## How it is built

The `bench` module has two programs. `BenchmarkMain` runs simulations with the runner of the `spark` module and writes the time of every run as a line of CSV. `ReportMain` reads such a file and writes the tables and the picture. A third, `Environment`, describes the machine.

The jar of the module is not in the image of the server. `make bench` starts the programs in containers of that image with the jar added from `bench/build/libs`, as `bench/compose.yaml` says. What the programs write to their standard output is the file; what they log goes to the standard error and is shown.
