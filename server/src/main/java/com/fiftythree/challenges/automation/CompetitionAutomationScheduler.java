package com.fiftythree.challenges.automation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Drives the competition automation from inside the server, every minute.
 * Nothing outside (no cron, no open browser tab) has to call anything.
 *
 * <p>Running twice, on two instances, or straight after a restart is safe:
 * each step is a {@link JobRunner} job that happens once per challenge.
 * Switch off with {@code app.automation.enabled=false}.
 */
@Component
public class CompetitionAutomationScheduler {

  private static final Logger log = LoggerFactory.getLogger(CompetitionAutomationScheduler.class);

  private final CompetitionAutomationService automation;
  private final StatusAutomationService status;
  private final boolean enabled;

  public CompetitionAutomationScheduler(CompetitionAutomationService automation, StatusAutomationService status,
      @Value("${app.automation.enabled:true}") boolean enabled) {
    this.automation = automation;
    this.status = status;
    this.enabled = enabled;
  }

  @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT2M")
  public void tick() {
    if (!enabled) {
      return;
    }
    // Status first, so a challenge whose voting just ended is Finished before
    // its vote is frozen and the finalists are chosen.
    try {
      int moved = status.tick();
      if (moved > 0) log.info("Automatic status moved {} challenge(s)", moved);
    } catch (Exception e) {
      log.error("Automatic status tick failed", e);
    }
    try {
      int ran = automation.tick();
      if (ran > 0) log.info("Competition automation ran {} step(s)", ran);
    } catch (Exception e) {
      log.error("Competition automation tick failed", e);
    }
  }
}
