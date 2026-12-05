package com.fiftythree.challenges.readiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the {@link ReadinessEngine} reads, gathered by
 * {@link ReadinessService} from the existing tables. A plain holder with safe
 * defaults so tests can build exactly the situation they need.
 */
public class ReadinessFacts {

  /** The challenge as the catalogue returns it, including the {@code readiness} settings block. */
  public JsonNode challenge = JsonNodeFactory.instance.objectNode();
  public LocalDate today = LocalDate.now();

  /** Platform-level records (insurance, policies, staff, payment/tax config, templates). */
  public List<JsonNode> platform = new ArrayList<>();
  /** Manual verifications on this challenge, by requirement code. */
  public Map<String, JsonNode> approvals = new HashMap<>();
  /** Technical check evidence on this challenge, by check key. */
  public Map<String, JsonNode> evidence = new HashMap<>();
  /** Judges invited to this challenge (panelStatusHere pending or accepted). */
  public List<JudgeMatcher.Candidate> panel = new ArrayList<>();
  /** Hosts and the creator of this challenge (lower-case emails): they may not approve restricted items. */
  public Set<String> ownerEmails = new HashSet<>();
  /** Whether the challenge is run by a host (host-managed content). */
  public boolean hostManaged;

  public boolean promoterAppointed;
  /** published | draft | none */
  public String termsStatus = "none";
  /** null = no compliance gate record; else its launch_blocked flag. */
  public Boolean complianceGateBlocked;
  /** The VotingConfiguration row as JSON, or null when none. */
  public JsonNode votingConfig;
  public boolean consentWorkflowActive;
  public boolean rightsConfigured;
  /** challenge_result status, or "" when results were never calculated. */
  public String resultStatus = "";
  /** Confirmed hours each staff email already holds on other overlapping challenges. */
  public Map<String, Double> staffHoursElsewhere = new HashMap<>();
  /** Category weights (defaults when empty). */
  public Map<String, Integer> weights = new HashMap<>();
  /** Already live when readiness first saw it: gates are advisory. */
  public boolean grandfathered;
  /** Policy acceptances on this challenge: policy key → accepted version. */
  public Map<String, String> acceptances = new HashMap<>();
}
