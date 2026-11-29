package io.github.aleksamcode.collider.server.api;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationListener;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.javalin.http.sse.SseClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The open event streams: browsers that asked to be told what happens to simulations, over
 * server-sent events.
 *
 * <p>Everything is written to the streams by one thread of its own. The threads that run
 * simulations only hand their news to it, so a browser on a slow connection can never hold a
 * simulation up, and each stream receives its events in the order they happened.
 *
 * <p>A stream is started by that thread too: in one step it is sent what it begins with and marked
 * as started, and only a started stream is sent news. So nothing can be written to a stream ahead
 * of its beginning, and nothing that happens after its beginning is left out.
 *
 * <p>A stream that says nothing for a while is closed by proxies and browsers, so every stream is
 * sent a comment line at regular intervals. That also finds the streams whose browser has gone.
 */
public final class EventStreams implements SimulationListener, AutoCloseable {

  /** The event that carries a simulation, sent when it is created or changes. */
  public static final String SIMULATION = "simulation";

  /** The event that carries the figures of a run, sent when the run completes. */
  public static final String RUN = "run";

  /** The event sent when a simulation is removed. */
  public static final String REMOVED = "removed";

  private static final Logger LOG = LoggerFactory.getLogger(EventStreams.class);

  private final SimulationService service;
  private final Set<Stream> streams = ConcurrentHashMap.newKeySet();
  private final ScheduledExecutorService writer;
  private final ScheduledFuture<?> heartbeat;
  private final AtomicBoolean closed = new AtomicBoolean();

  /** One open stream. Apart from its fixed parts, it is only touched by the writer thread. */
  private static final class Stream {

    private final SseClient client;

    /** The simulation the stream is about; empty for a stream about all of them. */
    private final Optional<UUID> simulation;

    /** Set by the writer thread once the stream has been sent what it begins with. */
    private final AtomicBoolean started = new AtomicBoolean();

    /** When the newest simulation this stream was sent last changed. */
    private Instant newestSent = Instant.MIN;

    Stream(SseClient client, Optional<UUID> simulation) {
      this.client = client;
      this.simulation = simulation;
    }

    SseClient client() {
      return client;
    }

    boolean isStarted() {
      return started.get();
    }

    void start() {
      started.set(true);
    }

    /** Whether news of the simulation goes to this stream, which it does not before it started. */
    boolean isAbout(UUID id) {
      return isStarted() && (simulation.isEmpty() || simulation.get().equals(id));
    }

    /** Whether this stream is about that simulation alone, and has started. */
    boolean isOnlyAbout(UUID id) {
      return isStarted() && simulation.isPresent() && simulation.get().equals(id);
    }

    /**
     * Whether a simulation is news to this stream. A stream about one simulation starts with the
     * simulation as it is read at that moment, which can be newer than changes still waiting to be
     * written. Those are left out, so the browser never sees the simulation go back in time.
     */
    boolean isNews(SimulationView view) {
      if (simulation.isEmpty()) {
        return true;
      }
      if (view.updatedAt().isBefore(newestSent)) {
        return false;
      }
      newestSent = view.updatedAt();
      return true;
    }
  }

  /**
   * What the {@link #REMOVED} event carries.
   *
   * @param id the simulation that was removed
   */
  public record Removed(UUID id) {}

  /**
   * Creates the streams, with none open yet.
   *
   * @param service where the current state of a simulation is read for a new stream
   * @param heartbeat how often every stream is sent a comment line to keep it open
   */
  public EventStreams(SimulationService service, Duration heartbeat) {
    this.service = Objects.requireNonNull(service, "service");
    long interval = Objects.requireNonNull(heartbeat, "heartbeat").toMillis();
    if (interval < 1) {
      throw new IllegalArgumentException("heartbeat must be at least 1 ms but was " + heartbeat);
    }
    this.writer =
        Executors.newSingleThreadScheduledExecutor(task -> {
          Thread thread = new Thread(task, "event-streams");
          thread.setDaemon(true);
          return thread;
        });
    this.heartbeat =
        writer.scheduleAtFixedRate(this::keepOpen, interval, interval, TimeUnit.MILLISECONDS);
  }

  /** Opens a stream about every simulation. It carries their changes, but not their runs. */
  public void openForAll(SseClient client) {
    accept(new Stream(client, Optional.empty()), _ -> {});
  }

  /**
   * Opens a stream about one simulation. It starts with the simulation as it is now, and then
   * carries its changes and its runs.
   */
  public void openFor(UUID simulation, SseClient client) {
    accept(
        new Stream(client, Optional.of(simulation)),
        stream -> {
          Optional<SimulationView> current = service.find(simulation).map(SimulationView::of);
          if (current.isPresent()) {
            // Remembers how new this is, so that an older change still waiting is left out.
            stream.isNews(current.get());
            send(stream, SIMULATION, current.get());
          } else {
            // Removed between the request being accepted and the stream being started.
            send(stream, REMOVED, new Removed(simulation));
            end(stream);
          }
        });
  }

  /**
   * Accepts a stream, and has the writer thread start it: send what it begins with, and from then
   * on count it among the streams that are sent news.
   */
  // Whatever goes wrong while a stream is started must end that stream, not the writer thread.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void accept(Stream stream, Consumer<Stream> beginning) {
    if (closed.get()) {
      // The server is stopping. A stream opened now would never be written to or closed.
      stream.client().close();
      return;
    }
    streams.add(stream);
    stream.client().onClose(() -> streams.remove(stream));
    // Tells the web server that the answer is not finished when the request handler returns.
    stream.client().keepAlive();
    write(() -> {
      try {
        beginning.accept(stream);
        stream.start();
      } catch (RuntimeException e) {
        LOG.error("An event stream could not be started", e);
        end(stream);
      }
    });
  }

  private void end(Stream stream) {
    streams.remove(stream);
    stream.client().close();
  }

  /** The number of streams that are open and have been sent what they begin with. */
  public int open() {
    return (int) streams.stream().filter(Stream::isStarted).count();
  }

  @Override
  public void onChanged(Simulation simulation) {
    SimulationView view = SimulationView.of(simulation);
    write(() ->
        streams.stream()
            .filter(stream -> stream.isAbout(simulation.id()))
            .filter(stream -> stream.isNews(view))
            .forEach(stream -> send(stream, SIMULATION, view)));
  }

  @Override
  public void onRunCompleted(UUID simulationId, RunSummary summary) {
    RunOverview run = RunOverview.of(summary);
    write(() ->
        streams.stream()
            .filter(stream -> stream.isOnlyAbout(simulationId))
            .forEach(stream -> send(stream, RUN, run)));
  }

  @Override
  public void onRemoved(UUID simulationId) {
    Removed removed = new Removed(simulationId);
    write(() -> {
      // The streams about this simulation are closed as they are told, so a copy is walked.
      for (Stream stream : List.copyOf(streams)) {
        if (stream.isAbout(simulationId)) {
          send(stream, REMOVED, removed);
        }
        if (stream.isOnlyAbout(simulationId)) {
          // There is nothing more to say about a simulation that is gone.
          end(stream);
        }
      }
    });
  }

  private void keepOpen() {
    for (Stream stream : streams) {
      // A stream that has not started yet is left alone: its first line is its beginning.
      if (stream.isStarted()) {
        stream.client().sendComment("still here");
        forgetIfGone(stream);
      }
    }
  }

  private void send(Stream stream, String event, Object data) {
    stream.client().sendEvent(event, data);
    forgetIfGone(stream);
  }

  /** A write to a browser that has gone ends the stream instead of failing. */
  private void forgetIfGone(Stream stream) {
    if (stream.client().terminated()) {
      streams.remove(stream);
    }
  }

  private void write(Runnable work) {
    try {
      writer.execute(work);
    } catch (RejectedExecutionException e) {
      // Only once the server is stopping, when the streams are being closed anyway.
      LOG.debug("News arrived after the event streams were closed", e);
    }
  }

  /** Closes every stream. */
  @Override
  public void close() {
    closed.set(true);
    heartbeat.cancel(false);
    writer.shutdownNow();
    for (Stream stream : streams) {
      stream.client().close();
    }
    streams.clear();
  }
}
