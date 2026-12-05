package com.fiftythree.challenges.readiness;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A stage transition refused by the readiness gates. Extends
 * IllegalArgumentException so every existing admin path that already turns
 * those into a 400 with the message shows it to the person who tried.
 */
public class ReadinessGateException extends IllegalArgumentException {

  private final Stage target;
  private final transient List<Map<String, Object>> blockers;

  public ReadinessGateException(Stage target, List<Map<String, Object>> blockers) {
    super(message(target, blockers));
    this.target = target;
    this.blockers = List.copyOf(blockers);
  }

  public Stage target() {
    return target;
  }

  public List<Map<String, Object>> blockers() {
    return blockers;
  }

  private static String message(Stage target, List<Map<String, Object>> blockers) {
    String list = blockers.stream().limit(6)
        .map(b -> b.get("title") + " (" + b.get("status_label") + ")")
        .collect(Collectors.joining("; "));
    return "Readiness gate: this challenge cannot move to " + target.label() + " until "
        + blockers.size() + " critical requirement" + (blockers.size() == 1 ? " is" : "s are") + " met: "
        + list + (blockers.size() > 6 ? "; …" : "") + ". See the Readiness panel.";
  }
}
