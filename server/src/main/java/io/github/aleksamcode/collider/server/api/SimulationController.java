package io.github.aleksamcode.collider.server.api;

import io.avaje.http.api.Controller;
import io.avaje.http.api.Default;
import io.avaje.http.api.Delete;
import io.avaje.http.api.Get;
import io.avaje.http.api.OpenAPIResponse;
import io.avaje.http.api.Path;
import io.avaje.http.api.Post;
import io.avaje.http.api.Produces;
import io.avaje.http.api.Put;
import io.avaje.http.api.QueryParam;
import io.avaje.http.api.Valid;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.simulation.RunTiming;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.github.aleksamcode.collider.server.simulation.SimulationStatus;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * The simulations of the server.
 *
 * <p>The routes and the OpenAPI description of the API are generated from this class while
 * compiling: the summaries and descriptions there are the comments here.
 */
@Controller
@Path("/api/simulations")
@Valid
public final class SimulationController {

  private static final String NO_SUCH_SIMULATION = "There is no such simulation";

  private final SimulationService service;

  /** Creates the controller. */
  public SimulationController(SimulationService service) {
    this.service = Objects.requireNonNull(service, "service");
  }

  /**
   * Create a simulation.
   *
   * <p>The simulation is stored and waits in the queue until it is its turn to run.
   *
   * @param request the settings of the simulation, and what to call it
   * @return the new simulation, waiting to run
   */
  @Post
  @OpenAPIResponse(
      responseCode = 400,
      description = "The settings are not valid",
      type = ApiError.class)
  public SimulationView create(CreateRequest request) {
    return SimulationView.of(service.create(request.spec(), Simulation.nameFrom(request.name())));
  }

  /**
   * Name a simulation.
   *
   * <p>Calls a simulation something else, whatever it is doing. Without a name in the request, the
   * simulation has none afterwards.
   *
   * @param id the id of the simulation
   * @param request what to call the simulation
   * @return the simulation, under its new name
   */
  @Put("/{id}/name")
  @OpenAPIResponse(
      responseCode = 400,
      description = "The name is longer than a name may be",
      type = ApiError.class)
  @OpenAPIResponse(responseCode = 404, description = NO_SUCH_SIMULATION, type = ApiError.class)
  public SimulationView rename(UUID id, RenameRequest request) {
    return view(id, service.rename(id, Simulation.nameFrom(request.name())));
  }

  /**
   * List the simulations.
   *
   * <p>Gives one page of the simulations, the newest first, together with how many simulations and
   * pages there are. A page after the last one is empty.
   *
   * @param page the number of the page, starting at 1
   * @param size how many simulations a page holds, from 1 to 100
   * @param status only simulations in this status; may be given more than once, and left out for
   *     every status
   * @return the page
   */
  @Get
  @OpenAPIResponse(
      responseCode = 400,
      description = "The page or the size is outside its range, or a status is not known",
      type = ApiError.class)
  public SimulationPageView list(
      @Default("1") int page, @Default("20") int size, @QueryParam Set<SimulationStatus> status) {
    return SimulationPageView.of(service.page(page, size, List.copyOf(status)));
  }

  /**
   * Get a simulation.
   *
   * @param id the id of the simulation
   * @return the simulation
   */
  @Get("/{id}")
  @OpenAPIResponse(responseCode = 404, description = NO_SUCH_SIMULATION, type = ApiError.class)
  public SimulationView find(UUID id) {
    return view(id, service.find(id));
  }

  /**
   * Stop a simulation.
   *
   * <p>A simulation that is waiting is stopped at once. One that is running finishes its current
   * run and saves a snapshot first, so it is still RUNNING in the answer and becomes STOPPED
   * shortly after.
   *
   * @param id the id of the simulation
   * @return the simulation
   */
  @Post("/{id}/stop")
  @Produces(statusCode = 200)
  @OpenAPIResponse(responseCode = 404, description = NO_SUCH_SIMULATION, type = ApiError.class)
  @OpenAPIResponse(
      responseCode = 409,
      description = "The simulation is neither waiting nor running",
      type = ApiError.class)
  public SimulationView stop(UUID id) {
    return view(id, service.stop(id));
  }

  /**
   * Continue a simulation.
   *
   * <p>Puts a simulation that finished, was stopped, was interrupted or failed back in the queue.
   * It continues from its last snapshot and gives the results it would have given without the
   * pause.
   *
   * @param id the id of the simulation
   * @param request how far to run; an empty object keeps the current target
   * @return the simulation, waiting to run
   */
  @Post("/{id}/resume")
  @Produces(statusCode = 200)
  @OpenAPIResponse(
      responseCode = 400,
      description = "The target is not above the runs already completed",
      type = ApiError.class)
  @OpenAPIResponse(responseCode = 404, description = NO_SUCH_SIMULATION, type = ApiError.class)
  @OpenAPIResponse(
      responseCode = 409,
      description = "The simulation is waiting or running, or is being removed",
      type = ApiError.class)
  public SimulationView resume(UUID id, ResumeRequest request) {
    Integer target = request.targetRuns();
    OptionalInt targetRuns = target == null ? OptionalInt.empty() : OptionalInt.of(target);
    return view(id, service.resume(id, targetRuns));
  }

  /**
   * Remove a simulation.
   *
   * <p>Removes the simulation with its run summaries and its snapshot. A simulation that is waiting
   * or running has to be stopped first.
   *
   * @param id the id of the simulation
   */
  @Delete("/{id}")
  @OpenAPIResponse(responseCode = 404, description = NO_SUCH_SIMULATION, type = ApiError.class)
  @OpenAPIResponse(
      responseCode = 409,
      description = "The simulation is waiting or running",
      type = ApiError.class)
  public void delete(UUID id) {
    if (!service.delete(id)) {
      throw notFound(id);
    }
  }

  /**
   * List the runs of a simulation.
   *
   * <p>Gives the figures of every completed run, without the particle samples and example
   * collisions.
   *
   * @param id the id of the simulation
   * @return the runs, in run order
   */
  @Get("/{id}/runs")
  @OpenAPIResponse(responseCode = 404, description = NO_SUCH_SIMULATION, type = ApiError.class)
  public List<RunOverview> runs(UUID id) {
    requireSimulation(id);
    // What the runs reported first, and then how long they took: a run is stored with its
    // timing, so the timings read later have one for every run that was read.
    List<RunSummary> summaries = service.summaries(id);
    Map<Integer, RunTiming> timings = service.timings(id);
    return summaries.stream()
        .map(summary -> RunOverview.of(summary, timings.get(summary.run())))
        .toList();
  }

  /**
   * Get a run of a simulation.
   *
   * <p>Gives everything the run reported, including a sample of the beam and example collisions.
   *
   * @param id the id of the simulation
   * @param run the number of the run, starting at 1
   * @return the summary of the run
   */
  @Get("/{id}/runs/{run}")
  @OpenAPIResponse(
      responseCode = 404,
      description = "There is no such simulation, or it has not completed this run",
      type = ApiError.class)
  public RunSummary run(UUID id, int run) {
    requireSimulation(id);
    return service
        .summary(id, run)
        .orElseThrow(
            () -> new NotFoundException("Simulation " + id + " has not completed run " + run));
  }

  /**
   * Get the snapshot of a simulation.
   *
   * <p>Says when the beam was last saved, and after which run. That is where the simulation would
   * continue from: the runs it completed after that are done again, with the same results.
   *
   * @param id the id of the simulation
   * @return the latest snapshot
   */
  @Get("/{id}/snapshot")
  @OpenAPIResponse(
      responseCode = 404,
      description = "There is no such simulation, or it has no snapshot yet",
      type = ApiError.class)
  public SnapshotView snapshot(UUID id) {
    requireSimulation(id);
    return service
        .latestSnapshot(id)
        .map(SnapshotView::of)
        .orElseThrow(() -> new NotFoundException("Simulation " + id + " has no snapshot yet"));
  }

  private void requireSimulation(UUID id) {
    if (service.find(id).isEmpty()) {
      throw notFound(id);
    }
  }

  private static SimulationView view(UUID id, Optional<Simulation> simulation) {
    return simulation.map(SimulationView::of).orElseThrow(() -> notFound(id));
  }

  private static NotFoundException notFound(UUID id) {
    return new NotFoundException("There is no simulation " + id);
  }
}
