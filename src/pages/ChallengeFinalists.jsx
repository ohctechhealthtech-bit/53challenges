import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { weightPct } from '@/lib/weights';
import { useParams, useSearchParams, Link } from 'react-router-dom';
import { ArrowLeft, AlertTriangle } from 'lucide-react';
import { challengeApi } from '@/lib/challengeApi';
import { base44 } from '@/api/base44Client';
import { useAuth } from '@/lib/AuthContext';
import DiscoverToolbar from '@/components/challenges/discover/DiscoverToolbar';
import ReelFeed from '@/components/challenges/reel/ReelFeed';
import PreVotingCard from '@/components/challenges/lifecycle/PreVotingCard';
import LifecycleBanner from '@/components/challenges/lifecycle/LifecycleBanner';
import { fetchLifecycle } from '@/lib/lifecycle';
import VoteCardSkeleton from '@/components/challenges/discover/VoteCardSkeleton';
import EntryLightbox from '@/components/challenges/discover/EntryLightbox';
import { challengePhase, isVotingOpen, votingStartsAt } from '@/lib/challenges-data';
import { getPanelForCompetition, getCombinedResults } from '@/lib/votes';
import { getAuditReview, getJudges } from '@/lib/audit';
import { getPathwayForChallenge, getSeriesStandings, getPromotionsTo, getPromotedEntries } from '@/lib/pathways';
import PathwayStandings from '@/components/pathways/PathwayStandings';
import ShareToEarn from '@/components/challenges/ShareToEarn';
import TieBreakVoteBanner from '@/components/challenges/TieBreakVoteBanner';
import JudgeConflictNote, { JUDGE_CONFLICT_TEXT } from '@/components/challenges/JudgeConflictNote';
import PublishedWinners from '@/components/challenges/PublishedWinners';
import { Trophy as TrophyIcon, BadgeCheck, Users as UsersIcon, ScrollText } from 'lucide-react';
import { formatDateTime } from '@/lib/viralFormat';

export default function ChallengeFinalists() {
  const { id } = useParams();
  // "View entry" links open the feed at that entry (?entry=<id>).
  const [searchParams] = useSearchParams();
  const startEntryId = searchParams.get('entry') || '';
  const { isAuthenticated, user, navigateToLogin } = useAuth();
  const [challenge, setChallenge] = useState(null);
  const [entries, setEntries] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [search, setSearch] = useState('');
  const [division, setDivision] = useState('');
  const [state, setState] = useState('');
  const [sort, setSort] = useState('-community_votes');
  const [lightbox, setLightbox] = useState(null);
  const [votedIds, setVotedIds] = useState(() => new Set());
  const [voteCounts, setVoteCounts] = useState({});
  const [panel, setPanel] = useState(null);
  const [combined, setCombined] = useState({ rows: [], map: {} });
  const [auditReview, setAuditReview] = useState(null);
  const [published, setPublished] = useState(null);
  // The signed-in person judges this challenge: no voting (the server refuses it too).
  const [isJudge, setIsJudge] = useState(false);
  const [judges, setJudges] = useState([]);
  const [pathwayInfo, setPathwayInfo] = useState(null);
  const [seriesStandings, setSeriesStandings] = useState([]);
  const [commentCounts, setCommentCounts] = useState({});
  // Where the challenge is in its life, fresh from the server (the same
  // resolver the hero, cards and Explore use); refreshed when a countdown ends.
  const [life, setLife] = useState(null);
  const [subscribed, setSubscribed] = useState(false);
  const retries = useRef(0);

  useEffect(() => {
    if (!id) return undefined;
    let cancelled = false;
    fetchLifecycle(id).then((d) => {
      if (cancelled || !d) return;
      setLife(d);
      setSubscribed(!!d.notify?.subscribed);
    }).catch(() => { /* the challenge's own lifecycle is the fallback */ });
    return () => { cancelled = true; };
  }, [id, isAuthenticated]);

  // At zero: ask the server. If the stage has not moved yet (an approval or
  // restriction outstanding, or clocks a moment apart) ask again shortly.
  const refreshLifecycle = useCallback(async () => {
    const before = life?.lifecycle?.stage;
    try {
      const d = await fetchLifecycle(id);
      if (!d) return;
      setLife(d);
      setSubscribed(!!d.notify?.subscribed);
      if (d.lifecycle?.stage === before && retries.current < 12) {
        retries.current += 1;
        setTimeout(() => { refreshLifecycle(); }, 15000);
      } else {
        retries.current = 0;
      }
    } catch {
      if (retries.current < 12) { retries.current += 1; setTimeout(() => { refreshLifecycle(); }, 15000); }
    }
  }, [id, life?.lifecycle?.stage]);

  // Comment counts for every entry in this challenge, in one query.
  useEffect(() => {
    if (!id) return;
    let cancelled = false;
    base44.entities.EntryComment.filter({ challenge_id: id }, '-created_date', 1000)
      .then((rows) => {
        if (cancelled) return;
        const counts = {};
        for (const c of rows || []) counts[c.entry_id] = (counts[c.entry_id] || 0) + 1;
        setCommentCounts(counts);
      })
      .catch(() => {});
    return () => { cancelled = true; };
  }, [id]);

  useEffect(() => {
    (async () => {
      setLoading(true); setError('');
      try {
        const [ch, ents] = await Promise.all([
          challengeApi.getChallenge(id),
          challengeApi.listEntries(id, { sort: '-community_votes', limit: 500 }),
        ]);
        setChallenge(ch);
        let merged = ents || [];
        // Resolve pathway + merge promoted entries if this is a national final.
        const pInfo = await getPathwayForChallenge(id).catch(() => null);
        setPathwayInfo(pInfo);
        if (pInfo?.pathway?.type === 'series_championship') {
          setSeriesStandings(await getSeriesStandings(pInfo.pathway.id).catch(() => []));
        } else { setSeriesStandings([]); }
        if (pInfo?.isAnchor && (pInfo.pathway?.type === 'state_to_national' || pInfo.pathway?.type === 'local_to_state_to_national')) {
          const [promos, local] = await Promise.all([getPromotionsTo(id), getPromotedEntries(id)]);
          const srcIds = new Set((promos || []).map((p) => p.source_entry_id));
          const promoted = (local || [])
            .filter((e) => e.upstream_entry_id && srcIds.has(e.upstream_entry_id))
            .map((e) => ({ ...e, community_votes: e.vote_count || 0 }));
          merged = [...merged, ...promoted];
        }
        setEntries(merged);
      } catch (e) {
        setError(e?.message || 'Could not load finalists.');
      } finally {
        setLoading(false);
      }
    })();
  }, [id]);

  // Fetch per-entry vote counts + which entries the current user has voted,
  // so the UI shows accurate counts and the "Voted" state.
  useEffect(() => {
    if (!challenge?.id) return;
    (async () => {
      try {
        const res = await challengeApi.getChallengeVotes(challenge.id, isAuthenticated ? user?.email : null);
        setVotedIds(new Set(res.votedEntryIds || []));
        setIsJudge(!!res.isJudge);
        setVoteCounts(res.counts || {});
      } catch {
        // non-fatal — counts fall back to upstream entry data
      }
    })();
  }, [challenge?.id, isAuthenticated, user?.email]);

  // Winners published from the admin Results tab: the source of truth for
  // who won. The audited combined-results view below is only the fallback
  // for challenges finished before the Results tab existed.
  useEffect(() => {
    if (!challenge?.id) return undefined;
    let alive = true;
    setPublished(null);
    challengeApi.getPublishedResults(challenge.id).then((r) => alive && setPublished(r));
    return () => { alive = false; };
  }, [challenge?.id]);

  // Public weighting + locked combined results for this competition.
  useEffect(() => {
    if (!challenge?.id) return;
    (async () => {
      const p = await getPanelForCompetition(challenge.id);
      setPanel(p);
      if (p?.results_locked) {
        const cr = await getCombinedResults(challenge.id);
        setCombined(cr);
        const [ar, js] = await Promise.all([
          getAuditReview(challenge.id), getJudges(challenge.id),
        ]);
        setAuditReview(ar);
        setJudges(js || []);
      } else {
        setCombined({ rows: [], map: {} });
        setAuditReview(null); setJudges([]);
      }
    })();
  }, [challenge?.id]);

  // Voting (and taking a vote back) updates the page in place; the reel feed
  // asks the voter whether to move on to another challenge, rather than this
  // page sending them away on its own.
  const onVoteChange = (entryId, isVoted, newCount) => {
    setVotedIds((prev) => {
      const next = new Set(prev);
      if (isVoted) next.add(entryId); else next.delete(entryId);
      return next;
    });
    if (newCount != null) setVoteCounts((prev) => ({ ...prev, [entryId]: newCount }));
  };
  const onVoted = (entryId, newCount) => onVoteChange(entryId, true, newCount);

  const presentStates = useMemo(() => [...new Set(entries.map((e) => e.state).filter(Boolean))], [entries]);

  const lc = life?.lifecycle || challenge?.lifecycle || null;
  const onlyFinalists = !!lc && (lc.gallery === 'finalists' || !!lc.voting?.finalists_only);
  const filtered = useMemo(() => {
    return entries.filter((e) => {
      if (onlyFinalists && !e.is_finalist) return false;
      if (division && e.division !== division) return false;
      if (state && e.state !== state) return false;
      if (search) {
        const q = search.toLowerCase();
        if (!(`${e.title} ${e.creator_name}`.toLowerCase().includes(q))) return false;
      }
      return true;
    });
  }, [entries, division, state, search, onlyFinalists]);

  const sorted = useMemo(() => {
    const arr = [...filtered];
    const countFor = (e) => voteCounts[e.id] ?? e.community_votes ?? e.vote_count ?? 0;
    if (sort === '-submitted_at') {
      arr.sort((a, b) => new Date(b.submitted_at || 0) - new Date(a.submitted_at || 0));
    } else {
      arr.sort((a, b) => countFor(b) - countFor(a));
    }
    return arr;
  }, [filtered, sort, voteCounts]);

  // Group sorted entries by participant (creator) so the lightbox can scroll
  // content within a participant (right/left) and between participants (up/down).
  const participants = useMemo(() => {
    const groups = [];
    const byKey = {};
    for (const e of sorted) {
      const key = e.creator_name || e.user_name || 'Unknown';
      if (!byKey[key]) { byKey[key] = { name: key, items: [] }; groups.push(byKey[key]); }
      byKey[key].items.push(e);
    }
    return groups;
  }, [sorted]);

  // Map each entry id -> { p, c } position in the participants array.
  const entryPos = useMemo(() => {
    const m = {};
    participants.forEach((part, pi) => part.items.forEach((e, ci) => { m[e.id] = { p: pi, c: ci }; }));
    return m;
  }, [participants]);

  const openLightbox = (flatIndex) => {
    const e = sorted[flatIndex];
    if (!e) return;
    const pos = entryPos[e.id];
    if (pos) setLightbox(pos);
  };

  const reset = () => { setSearch(''); setDivision(''); setState(''); setSort('-community_votes'); };

  const canvas = 'min-h-screen bg-[#FDF8F1] text-stone-900';
  const title = challenge ? (challenge.theme || challenge.title) : '';

  // The main site's Discover & Vote layout: a cream canvas, a centred header,
  // a sticky toolbar and one column of cards. Loading shows the page's own
  // shape with card skeletons rather than a line of text.
  if (loading) return (
    <div className={canvas}>
      <div className="px-4 pb-6 pt-10 text-center sm:px-8">
        <h1 className="text-3xl font-extrabold tracking-tight text-stone-900 sm:text-4xl">Discover <span className="text-orange-500">&amp;</span> Vote</h1>
        <p className="mt-2 text-base text-stone-600 sm:text-lg">Browse creators and support your favorites</p>
      </div>
      <div className="mx-auto w-full max-w-3xl space-y-4 px-4 py-6 pb-16 sm:px-8">
        <VoteCardSkeleton />
        <VoteCardSkeleton />
        <VoteCardSkeleton />
      </div>
    </div>
  );
  if (error) return (
    <div className={canvas}><div className="px-4 py-24 text-center text-red-600">{error}</div></div>
  );
  if (!challenge) return (
    <div className={canvas}>
      <div className="px-4 py-24 text-center">
        <p className="text-stone-600">Challenge not found.</p>
        <Link to="/challenges" className="mt-4 inline-block text-teal-700 hover:underline">&larr; Back to challenges</Link>
      </div>
    </div>
  );

  const phase = challengePhase(challenge);
  const complianceBlocked = !!challenge.compliance_blocked;
  // Voting has its own window, set in Admin > All challenges ("Voting opens"
  // defaults to the start). No vote buttons outside it.
  const votingOpen = lc ? !!lc.voting?.open : isVotingOpen(challenge);
  const finished = lc ? !votingOpen && !['upcoming', 'voting_soon', 'entries_open', 'postponed'].includes(lc.stage) : phase === 'closed';
  const votingOpensAt = votingStartsAt(challenge);
  const PRE_VOTING = ['upcoming', 'voting_soon', 'entries_open', 'postponed'];
  const votingLater = lc ? PRE_VOTING.includes(lc.stage)
    : !votingOpen && !finished && votingOpensAt && Date.now() < new Date(votingOpensAt).getTime();
  // hidden | full | read_only | finalists — what the lifecycle allows the public to see.
  const gallery = lc?.gallery || (votingLater ? 'hidden' : 'full');
  const serverTime = life?.lifecycle?.server_time;
  const votingNotice = isJudge && votingOpen && !complianceBlocked ? JUDGE_CONFLICT_TEXT
    : votingOpen ? ''
    : lc ? lc.label
    : finished || complianceBlocked ? ''
    : votingLater ? `Voting opens ${formatDateTime(votingOpensAt)}` : 'Voting closed';
  const byTitle = (a, b) => String(a.title || '').localeCompare(String(b.title || ''));
  const list = sort === 'alphabetical' ? [...filtered].sort(byTitle) : sorted;
  const hasFilters = !!search.trim() || !!division || !!state;


  return (
    <div className={canvas}>
      <div className="px-4 pb-6 pt-10 text-center sm:px-8">
        <Link to="/challenges" className="mb-4 inline-flex items-center gap-1.5 text-sm text-stone-500 hover:text-stone-900">
          <ArrowLeft className="h-4 w-4" /> All challenges
        </Link>
        <h1 className="text-3xl font-extrabold tracking-tight text-stone-900 sm:text-4xl">Discover <span className="text-orange-500">&amp;</span> Vote</h1>
        <p className="mt-2 text-base text-stone-600 sm:text-lg">Browse creators and support your favorites</p>
        <h2 className="mt-5 font-heading text-xl font-bold text-stone-800 sm:text-2xl">{title}</h2>
        {/* The voting rules, before anyone votes (UX audit). */}
        {isJudge && !finished && <JudgeConflictNote className="mt-5" />}
        {!lc && !isJudge && !complianceBlocked && !votingLater && (
          <p className="mx-auto mt-3 max-w-xl rounded-xl bg-white px-4 py-2.5 text-sm text-stone-700 shadow-sm ring-1 ring-stone-200">
            {votingLater
              ? <>Voting opens <strong>{formatDateTime(votingOpensAt)}</strong>. You can browse the entries now and vote for your favourites once it opens.</>
              : votingOpen
              ? <>How voting works: <strong>one vote per entry</strong>, you can vote for as many entries as you like, and you can take a vote back while voting is open.{challenge.voting_ends_at ? <> Voting closes <strong>{formatDateTime(challenge.voting_ends_at)}</strong>.</> : null} You'll see "Vote recorded" when it counts.</>
              : phase === 'closed' ? <>Voting has closed. Final results are shown below.</> : <>Voting hasn't opened yet.</>}
          </p>
        )}
        {complianceBlocked && (
          <div className="mt-5 inline-flex items-center gap-2 rounded-xl border border-amber-300 bg-amber-50 px-5 py-3 text-sm font-semibold text-amber-800">
            <AlertTriangle className="h-4 w-4" /> Entries &amp; voting paused pending compliance review
          </div>
        )}
      </div>

      <TieBreakVoteBanner challengeId={challenge.id} />

      <ShareToEarn challengeId={challenge.id} title={title} />

      {panel && panel.weighting_visible && (
        <div className="mx-auto w-full max-w-3xl px-4 pt-6 sm:px-8">
          <div className="rounded-2xl border border-stone-200 bg-white p-4 shadow-sm">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h3 className="font-heading text-sm font-bold text-stone-900">Combined scoring weighting</h3>
                <p className="text-xs text-stone-500">Final result combines the judging panel with the public vote.</p>
              </div>
              <div className="flex items-center gap-2 text-sm font-semibold">
                <span className="rounded-lg bg-teal-50 px-3 py-1 text-teal-800">{weightPct(panel.judge_weight, 70)}% Judging</span>
                <span className="text-stone-400">+</span>
                <span className="rounded-lg bg-orange-50 px-3 py-1 text-orange-800">{weightPct(panel.public_weight, 30)}% Public Vote</span>
              </div>
            </div>
          </div>
        </div>
      )}

      {(!lc || votingOpen || lc.show_scores) && pathwayInfo?.pathway && (pathwayInfo.pathway.type === 'national_state_ranking' || pathwayInfo.pathway.type === 'series_championship') && (
        <div className="mx-auto w-full max-w-3xl px-4 py-6 sm:px-8">
          <h2 className="mb-3 flex items-center gap-2 font-heading text-xl font-bold text-stone-900">
            {pathwayInfo.pathway.type === 'series_championship' ? <TrophyIcon className="h-5 w-5 text-amber-500" /> : <UsersIcon className="h-5 w-5 text-teal-600" />}
            {pathwayInfo.pathway.type === 'series_championship' ? 'Series standings' : 'National & state rankings'}
          </h2>
          <PathwayStandings pathway={pathwayInfo.pathway} entries={entries} standings={seriesStandings} />
        </div>
      )}

      {published?.published && <PublishedWinners results={published} />}

      {(!lc || lc.show_scores) && !published?.published && panel?.results_locked && (
        <div className="mx-auto w-full max-w-3xl px-4 py-6 sm:px-8">
          {auditReview?.status !== 'signed_off' ? (
            <div className="flex items-start gap-3 rounded-2xl border border-amber-300 bg-amber-50 p-5">
              <ScrollText className="mt-0.5 h-5 w-5 shrink-0 text-amber-600" />
              <div>
                <h2 className="font-heading text-lg font-bold text-amber-800">Results pending independent audit</h2>
                <p className="mt-1 text-sm text-stone-600">Final placings are verified but not yet announced. Winners and prize payouts are held until the audit sign-off is complete.</p>
              </div>
            </div>
          ) : (
            <>
              <div className="mb-4 rounded-2xl border border-emerald-200 bg-emerald-50 p-5">
                <div className="flex flex-wrap items-center gap-3">
                  <BadgeCheck className="h-5 w-5 text-emerald-600" />
                  <span className="font-heading text-lg font-bold text-emerald-800">Independently audited</span>
                  <span className="text-xs text-stone-500">Signed off{auditReview?.sign_off_at ? ' ' + new Date(auditReview.sign_off_at).toLocaleDateString() : ''} by {auditReview?.sign_off_name}</span>
                </div>
                <div className="mt-3 flex flex-wrap gap-x-6 gap-y-1 text-xs text-stone-600">
                  <span><b className="text-stone-900">Judging method:</b> Blind judging &mdash; {weightPct(panel?.judge_weight, 70)}% judging / {weightPct(panel?.public_weight, 30)}% public vote</span>
                  {panel?.criteria?.length > 0 && <span><b className="text-stone-900">Criteria:</b> {panel.criteria.map((c) => c.name).join(' / ')}</span>}
                </div>
                {judges.length > 0 && (
                  <div className="mt-2 flex flex-wrap items-center gap-2 text-xs text-stone-600">
                    <UsersIcon className="h-3.5 w-3.5" />
                    <b className="text-stone-900">Judge credits:</b>
                    {judges.map((j) => (
                      <span key={j.id} className="rounded-full bg-white px-2.5 py-0.5 text-xs font-semibold text-stone-700 ring-1 ring-stone-200">{j.name}</span>
                    ))}
                  </div>
                )}
                {auditReview?.routed_to && (
                  <p className="mt-2 text-xs text-orange-700">Routing for resolution: {auditReview.routed_to} / re-audit #{auditReview.re_audit_count}</p>
                )}
              </div>

              {combined.rows.length > 0 && (
                <>
                  <h2 className="mb-3 flex items-center gap-2 font-heading text-xl font-bold text-stone-900"><TrophyIcon className="h-5 w-5 text-amber-500" /> Final results</h2>
                  <div className="overflow-hidden rounded-2xl border border-stone-200 bg-white shadow-sm">
                    <ol className="divide-y divide-stone-100">
                      {combined.rows.map((r) => {
                        const e = entries.find((en) => en.id === r.entry_id);
                        const top = r.combined_rank <= 3;
                        return (
                          <li key={r.entry_id} className="flex items-center justify-between gap-3 px-4 py-3">
                            <div className="flex min-w-0 items-center gap-3">
                              <span className={'grid h-8 w-8 shrink-0 place-items-center rounded-full text-sm font-extrabold ' + (top ? 'bg-orange-500 text-white' : 'bg-stone-100 text-stone-600')}>{r.combined_rank}</span>
                              <div className="min-w-0">
                                <p className="truncate text-sm font-semibold text-stone-900">{e?.title || r.entry_title || ('Entry ' + r.entry_id)}</p>
                                <p className="text-xs text-stone-500">{e?.creator_name || r.creator_name || ''}</p>
                              </div>
                            </div>
                            <div className="flex items-center gap-4 text-xs text-stone-500">
                              <span>Judge <b className="text-stone-900">{r.judge_score.toFixed(1)}</b></span>
                              <span>Public <b className="text-stone-900">{r.public_score.toFixed(1)}</b> <span className="opacity-60">({r.public_votes}v)</span></span>
                              <span className="font-heading text-lg font-extrabold text-teal-700">{r.combined_score.toFixed(2)}</span>
                            </div>
                          </li>
                        );
                      })}
                    </ol>
                  </div>
                </>
              )}
            </>
          )}
        </div>
      )}

      {gallery === 'hidden' ? (
        votingLater ? (
          <PreVotingCard
            challenge={challenge}
            lifecycle={lc || { stage: 'voting_soon', voting: { opens_at: votingOpensAt }, countdown: votingOpensAt ? { label: 'Voting opens in', target: votingOpensAt } : null }}
            serverTime={serverTime}
            subscribed={subscribed}
            onSubscribed={setSubscribed}
            isAuthenticated={isAuthenticated}
            onLogin={() => navigateToLogin?.()}
            onZero={refreshLifecycle}
          />
        ) : (
          <LifecycleBanner challenge={challenge} lifecycle={lc} serverTime={serverTime} onZero={refreshLifecycle} blocking />
        )
      ) : (<>
      {lc && <LifecycleBanner challenge={challenge} lifecycle={lc} serverTime={serverTime} onZero={refreshLifecycle} />}
      <DiscoverToolbar
        search={search} setSearch={setSearch}
        division={division} setDivision={setDivision}
        state={state} setState={setState}
        sort={sort} setSort={setSort}
        states={presentStates}
        onReset={reset}
        resultCount={list.length}
        loading={loading}
      />

      <div className="w-full px-0 py-4 pb-16 sm:px-8">
        {list.length ? (
          <ReelFeed
            entries={list}
            startEntryId={startEntryId}
            showRanks={!lc || !!lc.show_scores || votingOpen}
            votedIds={votedIds}
            voteCounts={voteCounts}
            commentCounts={commentCounts}
            finished={finished}
            complianceBlocked={complianceBlocked}
            votingNotice={votingNotice}
            onVoteChange={onVoteChange}
            onOpen={openLightbox}
          />
        ) : (
          <div className="flex flex-col items-center justify-center py-20 text-center">
            <div className="mb-5 flex h-20 w-20 items-center justify-center rounded-full bg-orange-100 text-4xl">
              {hasFilters ? '🔍' : '🎨'}
            </div>
            <p className="text-xl font-bold text-stone-900">
              {hasFilters ? 'No entries match just yet' : 'Finalists will appear here after review'}
            </p>
            <p className="mt-2 max-w-sm text-base text-stone-600">
              {hasFilters
                ? 'Try a different search term or clear a filter. Your favourite might be one chip away.'
                : 'Approved entries from this challenge show up here once our team has reviewed them.'}
            </p>
            {hasFilters && (
              <button
                type="button"
                onClick={reset}
                className="mt-5 min-h-[44px] rounded-full bg-teal-600 px-6 font-semibold text-white transition-colors hover:bg-teal-700 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-500 focus-visible:ring-offset-2"
              >
                Clear All Filters
              </button>
            )}
          </div>
        )}
      </div>
      </>)}

      {lightbox && participants[lightbox.p] && (
        <EntryLightbox
          participants={participants}
          p={lightbox.p}
          c={Math.min(lightbox.c, (participants[lightbox.p].items.length - 1))}
          finished={finished}
          votingOpen={votingOpen && !isJudge}
          votedEntryIds={votedIds}
          voteCounts={voteCounts}
          onVoted={onVoted}
          onClose={() => setLightbox(null)}
          onNavigate={(np, nc) => setLightbox({ p: np, c: nc })}
        />
      )}
    </div>
  );
}
