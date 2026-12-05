import { Link } from 'react-router-dom';
import { ArrowLeft, Ban, CheckCircle2, Clock, Gavel, Hourglass, PauseCircle, ShieldCheck, Trophy } from 'lucide-react';
import { TONE_CLASSES, officialTime } from '@/lib/lifecycle';
import Countdown from './Countdown';

const ICONS = {
  voting_open: CheckCircle2, voting_closed: ShieldCheck, finalists: Trophy, judging: Gavel,
  results_pending: Hourglass, results_published: Trophy, suspended: PauseCircle, on_hold: PauseCircle,
  awaiting_approval: Clock, cancelled: Ban, unavailable: Clock,
};

/**
 * The Vote page's status line: the lifecycle badge, its message and, while
 * voting is open, "Voting closes in …". With {@code blocking} it is the whole
 * page (suspended, cancelled, awaiting approval…) with a way back.
 */
export default function LifecycleBanner({ challenge, lifecycle, serverTime, onZero, blocking = false }) {
  if (!lifecycle) return null;
  const Icon = ICONS[lifecycle.stage] || Clock;
  const tone = TONE_CLASSES[lifecycle.tone] || TONE_CLASSES.neutral;
  const closes = lifecycle.voting?.closes_at ? officialTime(lifecycle.voting.closes_at, lifecycle.time_zone) : null;

  return (
    <div className={`mx-auto w-full max-w-3xl px-4 sm:px-8 ${blocking ? 'py-10' : 'pt-6'}`}>
      <div className={`rounded-2xl border border-stone-200 bg-white shadow-sm ${blocking ? 'p-8 text-center' : 'p-4 sm:p-5'}`}>
        <div className={`flex flex-wrap items-center gap-3 ${blocking ? 'justify-center' : 'justify-between'}`}>
          <span className={`inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-sm font-bold ${tone}`}>
            <Icon className="h-4 w-4" aria-hidden="true" /> {lifecycle.label}
          </span>
          {!blocking && lifecycle.countdown?.target && (
            <span className="text-sm font-semibold text-stone-700">
              <Countdown compact target={lifecycle.countdown.target} serverTime={serverTime} label={lifecycle.countdown.label} onZero={onZero} />
            </span>
          )}
        </div>
        <p className={`text-sm text-stone-700 ${blocking ? 'mx-auto mt-4 max-w-md text-base' : 'mt-2'}`}>{lifecycle.message}</p>
        {!blocking && lifecycle.voting?.open && closes && (
          <p className="mt-1 text-xs text-stone-500">Voting closes {closes.date} at {closes.time} ({closes.city} time).</p>
        )}
        {blocking && (
          <Link to={`/challenges/${challenge.id}`} className="mt-6 inline-flex min-h-[44px] items-center gap-2 rounded-full bg-stone-900 px-6 font-semibold text-white hover:bg-stone-800">
            <ArrowLeft className="h-4 w-4" /> Back to Challenge
          </Link>
        )}
      </div>
    </div>
  );
}
