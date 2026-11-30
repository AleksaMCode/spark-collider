package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Checks what happens when news keeps arriving for a stream at the very moment the stream is given
 * up on. Every stream here has room for a single item of news, so that the news that arrives then
 * finds the line full.
 */
@Timeout(120)
// The connections are kept open for the whole test and closed after it, and whatever goes wrong
// for someone who brings news is exactly what the test collects.
@SuppressWarnings({"PMD.CloseResource", "PMD.AvoidCatchingGenericException"})
class FullLineStreamTest {

  private static final int STREAMS = 150;
  private static final int PUBLISHERS = 8;
  private static final int NEWS_FROM_EACH = 2_000;

  private final ApiFixture api = new ApiFixture(1);
  private final SimulationService service = api.service();
  private final EventStreams streams = api.streams();
  private final List<Socket> connections = new ArrayList<>();

  @AfterEach
  void stopServer() throws IOException {
    for (Socket connection : connections) {
      connection.close();
    }
    api.close();
  }

  /** Asks for the stream about every simulation over a bare connection, and never reads it. */
  private void askAndNeverRead() throws IOException {
    URI address = URI.create(api.address());
    Socket connection = new Socket();
    connections.add(connection);
    connection.connect(
        new InetSocketAddress(
            address.getHost().replace("[", "").replace("]", ""), address.getPort()));
    String request =
        "GET " + EventRoutes.ALL + " HTTP/1.1\r\nHost: test\r\nAccept: text/event-stream\r\n\r\n";
    connection.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
    connection.getOutputStream().flush();
  }

  private void awaitOpenStreams(int count) throws InterruptedException {
    long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
    while (streams.open() != count) {
      assertThat(System.nanoTime()).as("streams open: %s", streams.open()).isLessThan(deadline);
      Thread.sleep(20);
    }
  }

  @Test
  void newsArrivingWhileStreamsAreGivenUpOnBreaksNothing()
      throws IOException, InterruptedException {
    Simulation created = service.create(ApiFixture.SPEC);
    for (int i = 0; i < STREAMS; i++) {
      askAndNeverRead();
    }
    awaitOpenStreams(STREAMS);

    // Several bringers of news at once: while one gives a stream up, another still has news for it.
    Queue<RuntimeException> failures = new ConcurrentLinkedQueue<>();
    CountDownLatch go = new CountDownLatch(1);
    List<Thread> publishers = new ArrayList<>();
    for (int i = 0; i < PUBLISHERS; i++) {
      Thread publisher =
          new Thread(
              () -> {
                try {
                  go.await();
                  for (int n = 0; n < NEWS_FROM_EACH; n++) {
                    streams.onChanged(created);
                  }
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                } catch (RuntimeException e) {
                  failures.add(e);
                }
              },
              "publisher-" + i);
      publishers.add(publisher);
      publisher.start();
    }
    go.countDown();
    for (Thread publisher : publishers) {
      publisher.join();
    }

    // Nobody who brought news was failed for it, and every stream that fell behind is gone.
    assertThat(failures).isEmpty();
    awaitOpenStreams(0);
  }
}
