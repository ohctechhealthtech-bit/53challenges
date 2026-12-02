package com.fiftythree.challenges.operations;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The public transparency report of a season's funds: totals only, no names or emails. */
@RestController
public class FundsReportController {

  private final FundsService funds;

  public FundsReportController(FundsService funds) {
    this.funds = funds;
  }

  @GetMapping("/api/apps/{appId}/functions/fundsReport")
  public ResponseEntity<?> report(@RequestParam("season") String season) {
    try {
      return ResponseEntity.ok(funds.publicReport(season));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
    }
  }
}
