import { Link } from 'react-router-dom';
import {
  Trophy, FileText, Heart, Gavel, Building2, Handshake, Upload, ShieldCheck, Briefcase,
  ArrowRight, Calendar, BarChart3, Bell, Lightbulb, ChevronRight,
} from 'lucide-react';
import EntryThumb from '@/components/dashboard/EntryThumb';
import HomeShortcuts from '@/components/dashboard/HomeShortcuts';

const BLUE = '#2e5bff';
const RED = '#f15249';
const TEAL = '#0a8882';
const AMBER = '#f59e0b';

const ADMIN_LINKS = [
  { to: '/dashboard', label: 'Admin Dashboard', icon: ShieldCheck },
  { to: '/judging', label: 'Judging', icon: Gavel },
  { to: '/judge-portal', label: 'Judge Portal', icon: Gavel },
  { to: '/vote-fraud', label: 'Vote Fraud', icon: ShieldCheck },
  { to: '/audit', label: 'Audit', icon: ShieldCheck },
  { to: '/pathways', label: 'Pathways', icon: Building2 },
  { to: '/marketing', label: 'Marketing', icon: Handshake },
  { to: '/reporting', label: 'Reporting', icon: Briefcase },
  { to: '/coming-soon', label: 'Launch Manager', icon: Upload },
];

/**
 * Home overview tab: the user's challenges, and what they can do next given
 * the roles this session holds. 53 Classes is a separate site with its own
 * data now, so it is only linked from the promo strip, never shown here.
 *
 * Roles come in from MyDashboard (the same checks the header's role switcher
 * uses), so a judge is never invited to judge and a sponsor is never asked to
 * become one.
 */
export default function DashboardHome({
  entries, votes, hostInquiries, isAdmin, isJudge, isSponsor, isHost, judgeApplied, sponsorApplied,
}) {
  const latest = entries[0] || null;
  const pendingEntries = entries.filter((e) => (e.status || '').toLowerCase() === 'pending');
  const approvedEntries = entries.filter((e) => (e.status || '').toLowerCase() === 'approved');
  const activeInquiry = hostInquiries[0] || null;

  // Invitations only for what this account is not already, and has not
  // already applied to be (a judge application still in review counts).
  const inviteJudge = !isJudge && !isAdmin && !judgeApplied;
  const inviteSponsor = !isSponsor && !isAdmin && !sponsorApplied;
  const nothingToDo = approvedEntries.length === 0 && pendingEntries.length === 0 && !inviteJudge && !inviteSponsor;

  return (
    <div className="space-y-6">
      {/* ── Top row: Active challenge + Progress snapshot ── */}
      <div className="grid gap-4 lg:grid-cols-2">
        <FocusCard icon={Trophy} color={RED} title="Your active challenge">
          {latest ? (
            <div className="mt-4">
              <div className="flex gap-4">
                <EntryThumb entry={latest} />
                <div className="min-w-0 flex-1">
                  <h3 className="line-clamp-2 font-bold text-slate-900">{latest.challenge_title || 'Your challenge'}</h3>
                  <span className="mt-1 inline-block rounded-full bg-red-50 px-2.5 py-0.5 text-xs font-semibold text-red-600">
                    {approvedEntries.length ? 'Entry is live' : 'Awaiting approval'}
                  </span>
                </div>
              </div>
              <Link
                to={latest.challenge_id ? `/challenges/${latest.challenge_id}` : '/challenges'}
                className="mt-4 inline-flex items-center gap-1.5 rounded-lg px-4 py-2 text-sm font-bold text-white"
                style={{ backgroundColor: RED }}
              >
                View challenge <ArrowRight className="h-4 w-4" />
              </Link>
            </div>
          ) : (
            <EmptyState text="No active challenge right now." cta="Find a challenge" to="/challenges" color={RED} />
          )}
        </FocusCard>

        <FocusCard icon={BarChart3} color={TEAL} title="Progress snapshot">
          <div className="mt-4 flex flex-wrap items-center gap-6">
            <Metric icon={Trophy} value={entries.length} label={entries.length === 1 ? 'entry' : 'entries'} color={RED} />
            <Metric icon={Heart} value={votes} label="votes cast" color={BLUE} />
          </div>
          {(isHost || activeInquiry) && (
            <Link
              to={isHost ? '/host-dashboard' : '/host-a-challenge'}
              className="mt-4 flex items-center justify-between rounded-lg border border-slate-200 px-4 py-2.5 transition hover:bg-slate-50"
            >
              <span className="flex items-center gap-3">
                <Calendar className="h-4 w-4 shrink-0 text-slate-400" />
                <span>
                  <span className="block text-sm font-semibold text-slate-900">
                    {activeInquiry
                      ? (activeInquiry.challenge_title || activeInquiry.company_name || 'Your challenge request')
                      : 'Your host workspace'}
                  </span>
                  {activeInquiry && (
                    <span className="block text-xs capitalize text-slate-500">
                      {activeInquiry.pipeline_status?.replace(/_/g, ' ') || activeInquiry.status || 'in review'}
                    </span>
                  )}
                </span>
              </span>
              <ChevronRight className="h-5 w-5 shrink-0 text-slate-400" />
            </Link>
          )}
        </FocusCard>
      </div>

      {/* ── Needs your attention ── */}
      <FocusCard icon={Bell} color={AMBER} title="Needs your attention">
        <div className="mt-2 divide-y divide-slate-100">
          {approvedEntries.length > 0 && (
            <AttentionRow
              icon={FileText}
              text={`Your entry '${approvedEntries[0].title}' is live and open for votes.`}
              to="/my-entries"
            />
          )}
          {pendingEntries.length > 0 && (
            <AttentionRow
              icon={FileText}
              text={`Your entry '${pendingEntries[0].title}' is awaiting approval.`}
              to="/my-entries"
            />
          )}
          {inviteJudge && (
            <AttentionRow
              icon={Gavel}
              text="You've been invited to judge — apply to help decide national champions."
              to="/become-a-judge"
            />
          )}
          {inviteSponsor && (
            <AttentionRow
              icon={Handshake}
              text="Set up a sponsor profile to back a challenge with your brand."
              to="/run-a-challenge"
            />
          )}
          {nothingToDo && <div className="py-3 text-sm text-slate-500">You're all caught up. 🎉</div>}
        </div>
      </FocusCard>

      {/* ── Recommended next step ── */}
      <FocusCard icon={Lightbulb} color={TEAL} title="Recommended next step">
        <div className="mt-3 flex flex-wrap items-center justify-between gap-4">
          <p className="text-sm text-slate-600">
            {isJudge
              ? 'Score the entries allocated to you, then explore what else is running.'
              : 'Put your skills into a creative challenge, or vote for the entries you love.'}
          </p>
          <div className="flex flex-wrap gap-2">
            <Link
              to="/challenges"
              className="inline-flex items-center gap-1.5 rounded-lg px-4 py-2 text-sm font-bold text-white"
              style={{ backgroundColor: TEAL }}
            >
              Explore challenges <ArrowRight className="h-4 w-4" />
            </Link>
            {isJudge ? (
              <Link to="/judge-portal" className={SECONDARY_BTN}>
                <Gavel className="h-4 w-4" /> Open judge portal
              </Link>
            ) : (
              <Link to="/challenges?phase=vote" className={SECONDARY_BTN}>
                <Heart className="h-4 w-4" /> Vote now
              </Link>
            )}
          </div>
        </div>
      </FocusCard>

      {/* Judge + Winnings shortcuts */}
      <HomeShortcuts judge={isJudge} />

      {/* Admin */}
      {isAdmin && (
        <FocusCard icon={ShieldCheck} color={BLUE} title="Administration">
          <p className="mt-1 text-sm text-slate-500">Platform management tools — admins only.</p>
          <div className="mt-4 grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
            {ADMIN_LINKS.map((l) => (
              <Link
                key={l.to}
                to={l.to}
                className="flex items-center justify-between rounded-lg border border-slate-200 px-4 py-2.5 text-sm font-semibold text-slate-700 transition hover:border-slate-300 hover:bg-slate-50"
              >
                <span className="inline-flex items-center gap-2"><l.icon className="h-4 w-4 text-slate-400" /> {l.label}</span>
                <ChevronRight className="h-4 w-4 text-slate-400" />
              </Link>
            ))}
          </div>
        </FocusCard>
      )}
    </div>
  );
}

const SECONDARY_BTN = 'inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-4 py-2 text-sm font-bold text-slate-700 transition hover:border-slate-300 hover:bg-slate-50';

function FocusCard({ icon: Icon, color, title, children }) {
  return (
    <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
      <h2 className="flex items-center gap-2 text-base font-bold text-slate-900">
        <span className="grid h-8 w-8 place-items-center rounded-lg" style={{ backgroundColor: `${color}1a`, color }}>
          <Icon className="h-4 w-4" />
        </span>
        {title}
      </h2>
      {children}
    </section>
  );
}

function Metric({ icon: Icon, value, label, color }) {
  return (
    <div className="flex items-center gap-2">
      <Icon className="h-4 w-4" style={{ color }} />
      <div>
        <p className="text-lg font-extrabold text-slate-900">{value}</p>
        <p className="text-xs text-slate-500">{label}</p>
      </div>
    </div>
  );
}

function AttentionRow({ icon: Icon, text, to }) {
  return (
    <Link to={to} className="flex items-center justify-between py-3 transition hover:bg-slate-50">
      <span className="flex items-center gap-3 text-sm text-slate-700">
        <span className="grid h-8 w-8 shrink-0 place-items-center rounded-lg bg-slate-100 text-slate-500">
          <Icon className="h-4 w-4" />
        </span>
        {text}
      </span>
      <ChevronRight className="h-5 w-5 text-slate-400" />
    </Link>
  );
}

function EmptyState({ text, cta, to, color }) {
  return (
    <div className="mt-4">
      <p className="text-sm text-slate-500">{text}</p>
      <Link
        to={to}
        className="mt-3 inline-flex items-center gap-1.5 rounded-lg px-4 py-2 text-sm font-bold text-white"
        style={{ backgroundColor: color }}
      >
        {cta} <ArrowRight className="h-4 w-4" />
      </Link>
    </div>
  );
}
