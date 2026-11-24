package com.fiftythree.challenges.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on @Scheduled jobs. The only one so far is the approval reminder
 * (ApprovalReminderService), which can be switched off with
 * app.approval-reminders.enabled=false.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {}
