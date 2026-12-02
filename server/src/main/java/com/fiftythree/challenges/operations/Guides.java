package com.fiftythree.challenges.operations;

import java.util.List;
import java.util.Map;

/** The "Field guide" text of each admin section: what it is for and what each field means. */
final class Guides {

  private Guides() {}

  static Map<String, Object> of(String section) {
    return switch (section) {
      case "approvals" -> guide("Content approvals", "Entries waiting to be checked before they become public.",
          f("Approve", "Makes the entry public and votable; the entrant is emailed."),
          f("Reject", "Needs a reason, which the entrant is told."),
          f("Guardian", "A child's entry can only be approved after a guardian has consented."));
      case "challenges" -> guide("All challenges", "Every challenge on this site, its dates, status, judges and rules.",
          f("Status", "Draft is private; Open takes entries; Voting; Finished; Archived."),
          f("Judges", "Accepted / required. A highlighted row still needs judges."),
          f("How winners are decided", "Winners, awards and tie-breaks; locked once published."));
      case "entries" -> guide("Entries", "All entries of the chosen challenge and their review state.",
          f("Block", "Hides an entry from everyone; a reason is recorded."),
          f("Votes", "Counted votes only; excluded votes never count."));
      case "results" -> guide("Results", "Calculating, approving and publishing the winners.",
          f("Calculate", "Runs the results on the current scores and votes."),
          f("Tie break pending", "No winner until the tie is settled as the published rules say."),
          f("Approve", "Must be a different administrator from the one who sent the results."),
          f("Correction", "Changing published results needs a reason and a second approval."));
      case "scoring" -> guide("Judge scoring", "Every judge's scores per entry, and the combined score.",
          f("Criteria", "Four criteria, 0 to 25 each, total out of 100."),
          f("Combined", "Judges' average and public score, combined by the challenge's weights."));
      case "votes" -> guide("Votes & integrity", "Public votes with their checks.",
          f("Block", "The vote stops counting; the entry is recounted at once."),
          f("Flagged", "A check thought the vote suspicious; it still counts until blocked."));
      case "judges" -> guide("Judge roster", "Judges on the register and their invitations.",
          f("Level", "State, national or overall."), f("Active", "Only active judges can be invited."));
      case "config" -> guide("Stage & config", "Where a challenge is in its stages, finalists and weighting.",
          f("Finalists", "Chosen from the current results; ties at the cut-off are included."),
          f("Influence", "Weights and finalist places; locked once the challenge leaves Draft."));
      case "funds" -> guide("Funds", "The season's money: entry fees, contributions, payments and refunds.",
          f("Split", "How money marked 'split' divides between the two pools."),
          f("Refund", "Rejected or blocked paid entries; refunded through Stripe once."));
      case "exclusions" -> guide("Exclusions", "People who may not enter or vote.",
          f("Reason", "Organiser, judge, staff or immediate family."));
      case "sponsors" -> guide("Sponsors", "Sponsors, their tiers and enquiries.",
          f("Active", "Hidden sponsors are kept but not shown."));
      case "requests" -> guide("Host requests", "Proposals and enquiries from people who want to host.",
          f("Convert", "Turns a request into a draft challenge."));
      case "masters" -> guide("Masters & packages", "Categories, hosting packages, add-on services and templates.",
          f("Active", "Inactive items are kept but not offered."));
      case "stats" -> guide("Stats", "Counts across one challenge or all of them.",
          f("Counted votes", "Votes not excluded."));
      default -> guide("Admin", "This section's data and actions.");
    };
  }

  private static List<String> f(String name, String detail) {
    return List.of(name, detail);
  }

  @SafeVarargs
  private static Map<String, Object> guide(String title, String purpose, List<String>... fields) {
    return Map.of("title", title, "purpose", purpose, "fields", List.of(fields));
  }
}
