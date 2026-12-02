package com.fiftythree.challenges.hidden;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.lifecycle.LifecycleGateService;
import com.fiftythree.challenges.signoff.HostSignoffService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A hidden challenge is hidden at once and takes no entries or votes; restoring brings it back. */
class HiddenChallengesTest {

  private final HiddenChallengeRepository repo = mock(HiddenChallengeRepository.class);
  private final List<HiddenChallengeEntity> rows = new ArrayList<>();
  private HiddenChallenges hidden;

  @BeforeEach
  void setUp() {
    when(repo.findAll()).thenAnswer(i -> List.copyOf(rows));
    when(repo.findById(any())).thenReturn(Optional.empty());
    when(repo.save(any())).thenAnswer(i -> {
      HiddenChallengeEntity e = i.getArgument(0);
      rows.removeIf(r -> r.getChallengeId().equals(e.getChallengeId()));
      rows.add(e);
      return e;
    });
    org.mockito.Mockito.doAnswer(i -> { rows.removeIf(r -> r.getChallengeId().equals(i.getArgument(0))); return null; })
        .when(repo).deleteById(any());
    hidden = new HiddenChallenges(repo);
  }

  @Test
  void hideAndRestoreTakeEffectImmediately() {
    assertFalse(hidden.isHidden("c1"));
    hidden.hide("c1", "Celebrate your favorite hits", "archived season", "admin@x");
    assertTrue(hidden.isHidden("c1"));
    hidden.restore("c1");
    assertFalse(hidden.isHidden("c1"));
  }

  @Test
  void hiddenChallengeTakesNoEntriesOrVotes() {
    HostSignoffService signoffs = mock(HostSignoffService.class);
    when(signoffs.isAwaiting(any())).thenReturn(false);
    LifecycleGateService gates = new LifecycleGateService(signoffs);
    gates.setHiddenChallenges(hidden);
    assertFalse(gates.isEntryBlocked("c2"));
    hidden.hide("c2", "t", "r", "a");
    assertTrue(gates.isEntryBlocked("c2"));
    assertTrue(gates.isVoteBlocked("c2"));
  }

  @Test
  void blankIdIsNeverHidden() {
    assertFalse(hidden.isHidden(""));
    assertFalse(hidden.isHidden(null));
  }
}
