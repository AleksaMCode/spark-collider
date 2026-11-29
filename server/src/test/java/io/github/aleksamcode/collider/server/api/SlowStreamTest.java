package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Checks that a browser which stops reading its event stream harms nobody but itself. The slow
 * browser here is a bare connection that asks for a stream and then never reads a byte of it.
 */
@Timeout(120)
class SlowStreamTest {

  /** Far more than the connection can hold back, so that writing to it has to wait. */
  private static final int FLOOD = 200_000;

  private final ApiFixture api = new ApiFixture();
  private final SimulationService service = api.service();
  private final EventStreams streams = api.streams();
  private final HttpClient client = HttpClient.newHttpClient();

  @AfterEach
  void stopServer() {
    api.close();
    client.close();
  }

  private static String eventsOf(UUID id) {
    return EventRoutes.ONE.replace("{id}", id.toString());
  }

  /** Asks for a stream over a bare connection, and returns the connection without reading. */
  private Socket askAndNeverRead(String path) throws IOException {
    URI address = URI.create(api.address());
    Socket connection = new Socket();
    // A small buffer on this side, so that the server soon cannot send any more.
    connection.setReceiveBufferSize(1_024);
    connection.connect(
        new InetSocketAddress(
            address.getHost().replace("[", "").replace("]", ""), address.getPort()));
    String request = "GET " + path + " HTTP/1.1\r\nHost: test\r\nAccept: text/event-stream\r\n\r\n";
    connection.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
    connection.getOutputStream().flush();
    return connection;
  }

  private void awaitOpenStreams(int count) throws InterruptedException {
    long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
    while (streams.open() != count) {
      assertThat(System.nanoTime()).as("streams open: %s", streams.open()).isLessThan(deadline);
      Thread.sleep(20);
    }
  }

  @Test
  void browserThatStopsReadingHoldsUpNobodyElseAndIsDropped()
      throws IOException, InterruptedException {
    Simulation flooded = service.create(ApiFixture.SPEC);
    Simulation other = service.create(ApiFixture.SPEC);
    api.runHandedOver();
    RunSummary run = service.summary(flooded.id(), 1).orElseThrow();

    try (Socket slow = askAndNeverRead(eventsOf(flooded.id()));
        StreamListener healthy =
            new StreamListener(client, URI.create(api.address() + eventsOf(other.id())))) {
      assertThat(healthy.next().name()).isEqualTo(EventStreams.SIMULATION);
      awaitOpenStreams(2);

      // Far more news for the slow browser than its connection can take.
      for (int i = 0; i < FLOOD; i++) {
        streams.onRunCompleted(flooded.id(), run);
      }
      long published = System.nanoTime();
      streams.onChanged(service.find(other.id()).orElseThrow());

      // The other browser gets its news without waiting for the slow one.
      assertThat(healthy.next().name()).isEqualTo(EventStreams.SIMULATION);
      assertThat(Duration.ofNanos(System.nanoTime() - published))
          .isLessThan(Duration.ofSeconds(10));
      // And the slow one is given up on, not kept with a pile of news growing behind it.
      awaitOpenStreams(1);
      assertThat(slow.isConnected()).isTrue();
    }
  }
}
