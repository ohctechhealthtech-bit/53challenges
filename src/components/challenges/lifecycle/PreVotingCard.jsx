import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowLeft, Bell, BellRing, CalendarClock, Loader2, Share2 } from 'lucide-react';
import { toast } from 'sonner';
import { Image } from '@/components/ui/image';
import { officialTime, localTimeIfDifferent, setVotingReminder } from '@/lib/lifecycle';
import Countdown from './Countdown';

/**
 * Shown on the Vote page while public voting has not opened: the challenge,
 * when voting opens (official Australian time, the visitor's own underneath
 * when it differs), a live countdown, how voting works, and Notify me / Share
 * / Back. Everything comes from the challenge and its server lifecycle.
 */
export default function PreVotingCard({ challenge, lifecycle, serverTime, subscribed, onSubscribed, isAuthenticated, onLogin, onZero }) {
  const [busy, setBusy] = useState(false);
  const opensAt = lifecycle?.voting?.opens_at;
  const tz = lifecycle?.time_zone;
  const official = opensAt ? officialTime(opensAt, tz) : null;
  const local = opensAt ? localTimeIfDifferent(opensAt, tz) : null;
  const title = challenge.title || challenge.theme || 'This challenge';
  const postponed = lifecycle?.stage === 'postponed';
  const badge = postponed ? 'Voting postponed' : 'Voting opens soon';

  const notify = async () => {
    if (!isAuthenticated) { onLogin?.(); return; }
    setBusy(true);
    try {
      const res = await setVotingReminder(challenge.id, !subscribed);
      onSubscribed?.(!!res.subscribed);
      toast.success(res.subscribed ? "We'll email you the moment voting opens." : 'Reminder cancelled.');
    } catch (e) {
      toast.error(e?.message || 'Could not set the reminder. Please try again.');
    } finally {
      setBusy(false);
    }
  };

  const share = async () => {
    const url = `${window.location.origin}/challenges/${challenge.id}`;
    try {
      if (navigator.share) { await navigator.share({ title, text: `Vote in ${title} on 53 Challenges`, url }); return; }
      await navigator.clipboard.writeText(url);
      toast.success('Link copied');
    } catch { /* closed the share sheet */ }
  };

  return (
    <div className="mx-auto w-full max-w-3xl px-4 py-8 sm:px-8">
      <div className="overflow-hidden rounded-3xl border border-orange-200 bg-white shadow-lg">
        <div className="relative h-44 bg-gradient-to-br from-blue-600 via-violet-600 to-pink-500 sm:h-56">
          {challenge.cover_image && (
            <Image src={challenge.cover_image} alt="" className="absolute inset-0 h-full w-full opacity-90" fittingType="fill" />
          )}
          <div className="absolute inset-0 bg-gradient-to-t from-black/70 via-black/20 to-transparent" />
          <div className="absolute bottom-0 left-0 right-0 p-5 sm:p-6">
            <span className={`inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-bold uppercase tracking-wide ${postponed ? 'bg-amber-400 text-amber-950' : 'bg-white text-orange-700'}`}>
              <CalendarClock className="h-3.5 w-3.5" aria-hidden="true" /> {badge}
            </span>
            <h2 className="mt-2 font-heading text-2xl font-extrabold leading-tight text-white drop-shadow sm:text-3xl">{title}</h2>
          </div>
        </div>

        <div className="space-y-6 p-5 sm:p-8">
          <div className="text-center">
            <p className="font-heading text-2xl font-extrabold text-stone-900 sm:text-3xl">{postponed ? 'Voting has been postponed' : 'Get Ready to Vote!'}</p>
            {postponed ? (
              <p className="mt-2 text-base text-stone-600">{lifecycle?.message}</p>
            ) : official ? (
              <>
                <p className="mt-2 text-lg text-stone-700">Public voting opens on <strong className="text-stone-900">{official.date}</strong>.</p>
                <p className="mt-1 text-base font-semibold text-stone-800">{official.time} <span className="font-normal text-stone-500">({official.city} time)</span></p>
                {local && <p className="mt-1 text-sm text-stone-500">Your time: {local.date}, {local.time}</p>}
              </>
            ) : (
              <p className="mt-2 text-lg text-stone-700">The voting date will be announced soon.</p>
            )}
          </div>

          {lifecycle?.countdown?.target && (
            <Countdown target={lifecycle.countdown.target} serverTime={serverTime} label={lifecycle.countdown.label} onZero={onZero} />
          )}

          <div className="rounded-2xl bg-orange-50 p-4 text-sm text-stone-700 ring-1 ring-orange-100">
            <p className="font-semibold text-stone-900">How voting works</p>
            <p className="mt-1">
              Discover the creativity of our contestants and support your favourites when voting officially begins.
              You can vote for as many entries as you like, once each, and change your mind while voting is open.
              {lifecycle?.voting?.closes_at ? <> Voting closes on <strong>{officialTime(lifecycle.voting.closes_at, tz).date}</strong> at {officialTime(lifecycle.voting.closes_at, tz).time}.</> : null}
            </p>
          </div>

          <div className="flex flex-col gap-3 sm:flex-row">
            <button type="button" onClick={notify} disabled={busy}
              className="inline-flex min-h-[48px] flex-1 items-center justify-center gap-2 rounded-full bg-orange-500 px-5 font-bold text-white shadow-sm transition hover:bg-orange-600 disabled:opacity-60">
              {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : subscribed ? <BellRing className="h-4 w-4" /> : <Bell className="h-4 w-4" />}
              {subscribed ? "We'll notify you" : 'Notify Me When Voting Opens'}
            </button>
            <button type="button" onClick={share}
              className="inline-flex min-h-[48px] flex-1 items-center justify-center gap-2 rounded-full border border-stone-300 bg-white px-5 font-semibold text-stone-800 hover:bg-stone-50">
              <Share2 className="h-4 w-4" /> Share Challenge
            </button>
            <Link to={`/challenges/${challenge.id}`}
              className="inline-flex min-h-[48px] flex-1 items-center justify-center gap-2 rounded-full bg-stone-900 px-5 font-semibold text-white hover:bg-stone-800">
              <ArrowLeft className="h-4 w-4" /> Back to Challenge
            </Link>
          </div>
        </div>
      </div>
    </div>
  );
}
