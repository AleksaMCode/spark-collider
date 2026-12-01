package io.github.aleksamcode.collider.server.api;

import io.github.aleksamcode.collider.server.simulation.SimulationPage;
import java.util.List;

/**
 * One page of the simulations, as the API gives it.
 *
 * @param items the simulations on this page, the newest first
 * @param page the number of this page, starting at 1
 * @param size how many simulations a page holds
 * @param total how many simulations there are on all pages together
 * @param pages how many pages there are; 0 when there are no simulations
 */
public record SimulationPageView(
    List<SimulationView> items, int page, int size, long total, int pages) {

  /** Copies the items, so the page cannot change afterwards. */
  public SimulationPageView {
    items = List.copyOf(items);
  }

  /** The page as the API gives it. */
  public static SimulationPageView of(SimulationPage page) {
    return new SimulationPageView(
        page.items().stream().map(SimulationView::of).toList(),
        page.page(),
        page.size(),
        page.total(),
        page.pages());
  }
}
