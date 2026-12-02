package io.github.aleksamcode.collider.server.api;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.simulation.RunTiming;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationListener;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.github.aleksamcode.collider.server.simulation.SnapshotRecord;
import io.javalin.http.sse.SseClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The open event streams: browsers that asked to be told what happens to simulations, over
 * server-sent events.
 *
 * <p>Every stream has a line of news waiting to be written to it, and a thread of its own that
 * writes it. Whoever has news, a thread running a simulation for example, only puts it at the end
 * of the lines of the streams concerned and goes on. That never waits, so no browser can hold a
 * simulation up, and each stream receives its news in the order it happened.
 *
 * <p>A browser that reads slowly, or not at all, therefore delays nobody but itself. Its line has
 * room for a fixed number of items. When news arrives and the line is full, the browser is not
 * keeping up, and its stream is closed, connection and all: news is never left to pile up without
 * limit, and never left out of the middle of a stream. A browser that is cut off this way connects
 * again and starts from the simulation as it is then.
 *
 * <p>The first item in the line of a stream is its beginning, put there before the stream can be
 * given any news. So a stream always begins with what it is meant to begin with, and nothing that
 * happens afterwards is left out.
 *
 * <p>A stream that says nothing for a while is closed by proxies and browsers, so every stream is
 * sent a comment line at regular intervals.
 */
public final class EventStreams implements SimulationListener, AutoCloseable {

  /** The event that carries a simulation, sent when it is created or changes. */
  public static final String SIMULATION = "simulation";

  /** The event that carries the figures of a run, sent when the run completes. */
  public static final String RUN = "run";

  /** The event that says when the beam was last saved, sent when it is saved. */
  public static final String SNAPSHOT = "snapshot";

  /** The event sent when a simulation is removed. */
  public static final String REMOVED = "removed";

  /**
   * How many items of news may wait to be written to one stream. A simulation produces two for
   * every run, and a third when it saves its beam, and a run on Spark takes seconds, so only a
   * browser that has stopped reading gets anywhere near this.
   */
  public static final int DEFAULT_WAITING_NEWS = 1_000;

  private static final Logger LOG = LoggerFactory.getLogger(EventStreams.class);

  private final SimulationService service;
  private final int waitingNews;
  private final Set<Stream> streams = ConcurrentHashMap.newKeySet();
  private final ScheduledExecutorService timer;
  private final ScheduledFuture<?> heartbeat;
  private final AtomicBoolean closed = new AtomicBoolean();

  /** Held while a stream is taken in, and while the streams are closed. */
  private final Lock admission = new ReentrantLock();

  /** One open stream. */
  private static final class Stream {

    private final SseClient client;

    /** The simulation the stream is about; empty for a stream about all of them. */
    private final Optional<UUID> simulation;

    /** What is waiting to be written to the stream, in the order it is to be written. */
    private final BlockingQueue<Runnable> line;

    /** The thread that writes to the stream, and the only one that does. */
    private final Thread writer;

    /** Set once the stream has been sent what it begins with. */
    private final AtomicBoolean started = new AtomicBoolean();

    /** Set once the stream is to be written to no more. */
    private final AtomicBoolean over = new AtomicBoolean();

    /** When the newest simulation this stream was sent last changed. Only the writer uses it. */
    private Instant newestSent = Instant.MIN;

    Stream(SseClient client, Optional<UUID> simulation, int waitingNews, Consumer<Stream> work) {
      this.client = client;
      this.simulation = simulation;
      this.line = new ArrayBlockingQueue<>(waitingNews);
      this.writer = Thread.ofVirtual().name("event-stream").unstarted(() -> work.accept(this));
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

    boolean isOver() {
      return over.get();
    }

    /**
     * Marks the stream as over.
     *
     * @return whether this call did; false if it was over already
     */
    boolean endNow() {
      return over.compareAndSet(false, true);
    }

    /**
     * Drops what is waiting to be written, and wakes the writer if it is waiting for more: it then
     * finds the stream over and stops.
     *
     * <p>Whoever brings news may still put some in the line while this happens, and may fill it.
     * That is no reason to fail: a writer is only ever waiting at an empty line, so one with
     * something in it needs no waking. The interruption is sent whatever the line holds.
     */
    void wakeWriter() {
      line.clear();
      boolean roomForWakeUp = line.offer(() -> {});
      if (!roomForWakeUp) {
        LOG.trace("The line of an ended event stream was filled again; its writer is awake");
      }
      writer.interrupt();
    }

    boolean isAbout(UUID id) {
      return simulation.isEmpty() || simulation.get().equals(id);
    }

    boolean isOnlyAbout(UUID id) {
      return simulation.isPresent() && simulation.get().equals(id);
    }

    /**
     * Whether a simulation is news to this stream. A stream about one simulation starts with the
     * simulation as it is read at that moment, which can be newer than changes already waiting in
     * its line. Those are left out, so the browser never sees the simulation go back in time.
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
   * Creates the streams, with none open yet, and room for {@link #DEFAULT_WAITING_NEWS} items of
   * news waiting for each.
   *
   * @param service where the current state of a simulation is read for a new stream
   * @param heartbeat how often every stream is sent a comment line to keep it open
   */
  public EventStreams(SimulationService service, Duration heartbeat) {
    this(service, heartbeat, DEFAULT_WAITING_NEWS);
  }

  /**
   * Creates the streams, with none open yet.
   *
   * @param service where the current state of a simulation is read for a new stream
   * @param heartbeat how often every stream is sent a comment line to keep it open
   * @param waitingNews how many items of news may wait to be written to one stream before the
   *     stream is closed for not keeping up
   */
  public EventStreams(SimulationService service, Duration heartbeat, int waitingNews) {
    this.service = Objects.requireNonNull(service, "service");
    long interval = Objects.requireNonNull(heartbeat, "heartbeat").toMillis();
    if (interval < 1) {
      throw new IllegalArgumentException("heartbeat must be at least 1 ms but was " + heartbeat);
    }
    if (waitingNews < 1) {
      throw new IllegalArgumentException("waitingNews must be at least 1 but was " + waitingNews);
    }
    this.waitingNews = waitingNews;
    this.timer =
        Executors.newSingleThreadScheduledExecutor(task -> {
          Thread thread = new Thread(task, "event-stream-heartbeat");
          thread.setDaemon(true);
          return thread;
        });
    this.heartbeat =
        timer.scheduleAtFixedRate(this::keepOpen, interval, interval, TimeUnit.MILLISECONDS);
  }

  /** Opens a stream about every simulation. It carries their changes, but not their runs. */
  public void openForAll(SseClient client) {
    accept(client, Optional.empty(), _ -> {});
  }

  /**
   * Opens a stream about one simulation. It starts with the simulation as it is now, and then
   * carries its changes and its runs.
   */
  public void openFor(UUID simulation, SseClient client) {
    accept(
        client,
        Optional.of(simulation),
        stream -> {
          Optional<SimulationView> current = service.find(simulation).map(SimulationView::of);
          if (current.isPresent()) {
            // Remembers how new this is, so that an older change waiting behind it is left out.
            stream.isNews(current.get());
            send(stream, SIMULATION, current.get());
          } else {
            // Removed between the request being accepted and the stream being started.
            send(stream, REMOVED, new Removed(simulation));
            end(stream);
          }
        });
  }

  private void accept(SseClient client, Optional<UUID> simulation, Consumer<Stream> beginning) {
    if (!admit(client, simulation, beginning)) {
      // The server is stopping. A stream opened now would never be written to or closed.
      client.close();
    }
  }

  /**
   * Takes a stream in, unless the streams have been closed. Deciding that and taking it in are one
   * step under the lock that {@link #close()} holds while it gathers the streams to end. So a
   * stream is either among those, or refused: none can slip in behind the closing and stay open.
   *
   * @return whether the stream was taken in
   */
  private boolean admit(SseClient client, Optional<UUID> simulation, Consumer<Stream> beginning) {
    admission.lock();
    try {
      if (closed.get()) {
        return false;
      }
      Stream stream = new Stream(client, simulation, waitingNews, this::write);
      // The beginning goes into the line before the stream can be given news, so it comes first.
      stream.line.add(() -> {
        beginning.accept(stream);
        stream.start();
      });
      streams.add(stream);
      client.onClose(() -> forget(stream));
      // Tells the web server that the answer is not finished when the request handler returns.
      client.keepAlive();
      stream.writer.start();
      return true;
    } finally {
      admission.unlock();
    }
  }

  /** What the thread of a stream does: write what is in its line, until the stream ends. */
  // Whatever goes wrong while writing to a stream ends that stream, and only that stream.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void write(Stream stream) {
    try {
      while (!stream.isOver() && !stream.client().terminated()) {
        stream.line.take().run();
      }
    } catch (InterruptedException e) {
      // The stream was given up on, or the server is stopping.
      Thread.currentThread().interrupt();
    } catch (RuntimeException e) {
      LOG.error("An event stream failed and is closed", e);
    } finally {
      end(stream);
    }
  }

  /** Ends a stream. Called from its own thread, which then finds it ended and stops. */
  private void end(Stream stream) {
    streams.remove(stream);
    stream.client().close();
  }

  /**
   * Ends a stream from outside its own thread: when its browser closed it, or when it is given up
   * on. This never waits, because it is called by whoever brought the news.
   *
   * <p>The connection is closed here and not left to the thread of the stream. That thread may be
   * in the middle of a write that the browser is not taking, and nothing says when, or whether,
   * such a write notices that it was interrupted. A browser whose stream is ended must see its
   * connection close, so that it connects again and starts from the simulation as it is then.
   */
  private void forget(Stream stream) {
    streams.remove(stream);
    if (!stream.endNow()) {
      return;
    }
    stream.wakeWriter();
    // On a thread of its own, in case closing has to wait for the write that is under way.
    Thread.ofVirtual().name("event-stream-close").start(stream.client()::close);
  }

  /** The number of streams that are open and have been sent what they begin with. */
  public int open() {
    return (int) streams.stream().filter(Stream::isStarted).count();
  }

  @Override
  public void onChanged(Simulation simulation) {
    SimulationView view = SimulationView.of(simulation);
    for (Stream stream : streams) {
      if (stream.isAbout(simulation.id())) {
        hand(
            stream,
            () -> {
              if (stream.isNews(view)) {
                send(stream, SIMULATION, view);
              }
            });
      }
    }
  }

  @Override
  public void onRunCompleted(UUID simulationId, RunSummary summary, RunTiming timing) {
    RunOverview run = RunOverview.of(summary, timing);
    for (Stream stream : streams) {
      if (stream.isOnlyAbout(simulationId)) {
        hand(stream, () -> send(stream, RUN, run));
      }
    }
  }

  @Override
  public void onSnapshotSaved(UUID simulationId, SnapshotRecord snapshot) {
    SnapshotView saved = SnapshotView.of(snapshot);
    for (Stream stream : streams) {
      if (stream.isOnlyAbout(simulationId)) {
        hand(stream, () -> send(stream, SNAPSHOT, saved));
      }
    }
  }

  @Override
  public void onRemoved(UUID simulationId) {
    Removed removed = new Removed(simulationId);
    for (Stream stream : streams) {
      if (stream.isAbout(simulationId)) {
        hand(
            stream,
            () -> {
              send(stream, REMOVED, removed);
              if (stream.isOnlyAbout(simulationId)) {
                // There is nothing more to say about a simulation that is gone.
                end(stream);
              }
            });
      }
    }
  }

  private void keepOpen() {
    for (Stream stream : streams) {
      // A stream that has not started yet is left alone: its first line is its beginning.
      if (stream.isStarted()) {
        hand(stream, () -> stream.client().sendComment("still here"));
      }
    }
  }

  /**
   * Puts something at the end of the line of a stream, without ever waiting. A stream whose line is
   * full is not being read, and is given up on.
   */
  private void hand(Stream stream, Runnable news) {
    if (!stream.line.offer(news) && streams.contains(stream)) {
      LOG.warn(
          "An event stream is closed: its browser did not read {} items of news in time",
          waitingNews);
      forget(stream);
    }
  }

  private static void send(Stream stream, String event, Object data) {
    stream.client().sendEvent(event, data);
  }

  /** Closes every stream, and refuses every stream that is opened from now on. */
  @Override
  public void close() {
    List<Stream> open;
    admission.lock();
    try {
      closed.set(true);
      heartbeat.cancel(false);
      timer.shutdownNow();
      open = List.copyOf(streams);
      streams.clear();
    } finally {
      admission.unlock();
    }
    // Outside the lock: closing a connection can take a moment, and must not keep a request
    // that arrives meanwhile from being refused.
    for (Stream stream : open) {
      if (stream.endNow()) {
        stream.wakeWriter();
      }
      stream.client().close();
    }
  }
}
