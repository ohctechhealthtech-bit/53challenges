package com.fiftythree.challenges.readiness;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The daily readiness pass: insurance renewal reminders (60/30/14/7 days),
 * then every upcoming or live challenge re-evaluated so expiring evidence,
 * lapsing insurance and approaching deadlines raise tasks and notices even
 * when nobody edits anything. Idempotent: a second run the same day writes
 * nothing new.
 */
@Component
public class ReadinessScheduler {

  private static final Logger log = LoggerFactory.getLogger(ReadinessScheduler.class);

  private final ReadinessService readiness;

  public ReadinessScheduler(ReadinessService readiness) {
    this.readiness = readiness;
  }

  @Scheduled(cron = "${app.readiness.daily-cron:0 15 6 * * *}", zone = "Australia/Sydney")
  public void daily() {
    try {
      log.info("Readiness daily run: {}", readiness.dailyRun("system:daily"));
    } catch (Exception e) {
      log.error("Readiness daily run failed", e);
    }
  }
}
