-- 012 - One vote per person per entry, enforced by the database.
--
-- The server already checks before saving, but two clicks at the same moment
-- could both pass that check. This index makes the second one fail safely.
--
-- BACK UP THE DATABASE FIRST. Run the steps in order, one at a time.

-- Step 1 (read only): any duplicates today? Note the result.
SELECT entry_id, user_email, COUNT(*) AS copies
FROM vote
GROUP BY entry_id, user_email
HAVING COUNT(*) > 1;

-- Step 2 (ONLY if step 1 returned rows): keep the earliest vote of each
-- duplicate pair, remove the extra copies.
DELETE v FROM vote v
JOIN vote keep
  ON keep.entry_id = v.entry_id
 AND keep.user_email = v.user_email
 AND (keep.created_date < v.created_date
      OR (keep.created_date = v.created_date AND keep.id < v.id));

-- Step 3: the rule itself. (Fails if duplicates remain: repeat step 2.)
CREATE UNIQUE INDEX IF NOT EXISTS uq_vote_entry_voter ON vote (entry_id, user_email);
