package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Listens to a stream of server-sent events for a test, the way a browser does: it keeps the
 * request open and reads events as they arrive.
 */
final class StreamListener implements AutoCloseable {

  private static final int PATIENCE_SECONDS = 20;
  private static final String EVENT = "event:";
  private static final String DATA = "data:";

  /**
   * One event of a stream.
   *
   * @param name the kind of event
   * @param data what it carries, as JSON
   */
  record Event(String name, String data) {}

  private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();
  private final Semaphore comments = new Semaphore(0);
  private final CountDownLatch ended = new CountDownLatch(1);
  private final CompletableFuture<HttpResponse<Stream<String>>> request;

  /** The name and the data of the event being read; empty between events. */
  private String name = "";

  private String data = "";

  /** Opens the stream at the address and starts reading it. */
  StreamListener(HttpClient client, URI address) {
    request =
        client.sendAsync(
            HttpRequest.newBuilder(address).header("Accept", "text/event-stream").build(),
            HttpResponse.BodyHandlers.ofLines());
    Thread reader = new Thread(this::read, "stream-listener");
    reader.setDaemon(true);
    reader.start();
  }

  // Whatever ends the reading, a closed connection included, ends the stream for the test.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void read() {
    try (Stream<String> lines = request.join().body()) {
      lines.forEach(this::readLine);
    } catch (RuntimeException ignored) {
      // The stream was closed, by the test or by the server.
    } finally {
      ended.countDown();
    }
  }

  private void readLine(String line) {
    if (line.startsWith(":")) {
      comments.release();
    } else if (line.startsWith(EVENT)) {
      name = line.substring(EVENT.length()).strip();
    } else if (line.startsWith(DATA)) {
      data = line.substring(DATA.length()).strip();
    } else if (line.isEmpty() && !name.isEmpty()) {
      // An empty line ends an event.
      events.add(new Event(name, data));
      name = "";
      data = "";
    }
  }

  /** The next event, waiting for it if it has not arrived yet. */
  Event next() throws InterruptedException {
    Event event = events.poll(PATIENCE_SECONDS, TimeUnit.SECONDS);
    assertThat(event).as("an event within %s seconds", PATIENCE_SECONDS).isNotNull();
    return event;
  }

  /** Waits for a number of comment lines, and says whether they came. */
  boolean awaitComments(int count) throws InterruptedException {
    return comments.tryAcquire(count, PATIENCE_SECONDS, TimeUnit.SECONDS);
  }

  /** Waits for the server to end the stream, and says whether it did. */
  boolean awaitEnd() throws InterruptedException {
    return ended.await(PATIENCE_SECONDS, TimeUnit.SECONDS);
  }

  /** Stops listening, as when a browser tab is closed. */
  @Override
  public void close() {
    if (request.isDone() && !request.isCompletedExceptionally()) {
      // Closing the lines closes the connection they are read from.
      request.join().body().close();
    } else {
      request.cancel(true);
    }
  }
}
