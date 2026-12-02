package io.github.aleksamcode.collider.server.api;

import io.avaje.http.api.Controller;
import io.avaje.http.api.Get;
import io.avaje.http.api.OpenAPIResponse;
import io.avaje.http.api.Path;
import io.avaje.http.api.Produces;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.simulation.RunTiming;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.javalin.http.Context;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The runs of a simulation as a file to download.
 *
 * <p>Apart from {@link SimulationController}, which answers in JSON: this answers with a file, and
 * says what to call it.
 */
@Controller
@Path("/api/simulations")
public final class RunExportController {

  private final SimulationService service;

  /** Creates the controller. */
  public RunExportController(SimulationService service) {
    this.service = Objects.requireNonNull(service, "service");
  }

  /**
   * Download the runs of a simulation as CSV.
   *
   * <p>Gives the figures of every completed run as a CSV file: a line of column names, then a line
   * for every run, in run order. After the figures of a run come the counts of its charge
   * histogram, one column for every bin. A simulation that is still running gives the runs it has
   * completed so far.
   *
   * @param id the id of the simulation
   * @return the file
   */
  @Get("/{id}/runs.csv")
  @Produces(RunsCsv.MEDIA_TYPE)
  @OpenAPIResponse(
      responseCode = 404,
      description = "There is no such simulation",
      type = ApiError.class)
  public String runsAsCsv(UUID id, Context context) {
    Simulation simulation =
        service.find(id).orElseThrow(() -> new NotFoundException("There is no simulation " + id));
    // What the runs reported first, and then how long they took: a run is stored with its
    // timing, so the timings read later have one for every run that was read. The other way
    // round, a run that completes in between would be given without its timing.
    List<RunSummary> summaries = service.summaries(id);
    Map<Integer, RunTiming> timings = service.timings(id);
    // Saved as a file under a name of its own, not shown in the browser.
    context.header(
        "Content-Disposition",
        "attachment; filename=\"" + RunsCsv.fileName(id, simulation.name()) + "\"");
    // A simulation that runs has more runs the next time it is asked.
    context.header("Cache-Control", "no-store");
    return RunsCsv.of(
        summaries.stream()
            .map(summary -> RunOverview.of(summary, timings.get(summary.run())))
            .toList());
  }
}
