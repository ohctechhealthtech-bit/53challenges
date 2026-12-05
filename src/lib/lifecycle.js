// A challenge's lifecycle comes from the server (one resolver for every
// page: hero, cards, Explore, Vote). This file formats it and keeps it live.
import { useEffect, useRef, useState } from 'react';
import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';

export const DEFAULT_TIME_ZONE = 'Australia/Sydney';

const CITY = {
  'Australia/Sydney': 'Sydney', 'Australia/Melbourne': 'Melbourne', 'Australia/Brisbane': 'Brisbane',
  'Australia/Adelaide': 'Adelaide', 'Australia/Darwin': 'Darwin', 'Australia/Perth': 'Perth',
  'Australia/Hobart': 'Hobart', 'Australia/Canberra': 'Canberra',
};

function parts(iso, timeZone, opts) {
  const d = new Date(iso);
  if (!iso || Number.isNaN(d.getTime())) return null;
  return Object.fromEntries(new Intl.DateTimeFormat('en-AU', { timeZone, ...opts })
    .formatToParts(d).map((p) => [p.type, p.value]));
}

/** 30-12-2026, in the given zone. */
export function formatDate(iso, timeZone = DEFAULT_TIME_ZONE) {
  const p = parts(iso, timeZone, { day: '2-digit', month: '2-digit', year: 'numeric' });
  return p ? `${p.day}-${p.month}-${p.year}` : '';
}

/** "9:00 am AEDT", in the given zone (daylight saving included). */
export function formatTime(iso, timeZone = DEFAULT_TIME_ZONE) {
  const p = parts(iso, timeZone, { hour: 'numeric', minute: '2-digit', hour12: true, timeZoneName: 'short' });
  return p ? `${p.hour}:${p.minute} ${(p.dayPeriod || '').toLowerCase()} ${p.timeZoneName || ''}`.trim() : '';
}

/** The official time of a moment: date, time and the zone's city. */
export function officialTime(iso, timeZone) {
  const tz = timeZone || DEFAULT_TIME_ZONE;
  return { date: formatDate(iso, tz), time: formatTime(iso, tz), city: CITY[tz] || tz.split('/').pop() };
}

/** The visitor's own time of a moment, when their zone differs from the official one (else null). */
export function localTimeIfDifferent(iso, timeZone) {
  let mine;
  try { mine = Intl.DateTimeFormat().resolvedOptions().timeZone; } catch { return null; }
  if (!mine || !iso) return null;
  const official = formatDate(iso, timeZone) + formatTime(iso, timeZone);
  const local = formatDate(iso, mine) + formatTime(iso, mine);
  if (official === local) return null;
  return { date: formatDate(iso, mine), time: formatTime(iso, mine) };
}

/** The lifecycle, fresh from the server, and whether this person asked to be notified. */
export async function fetchLifecycle(challengeId) {
  const res = await base44.functions.invoke('challengeLifecycle', {
    action: 'get', challenge_id: challengeId, session_token: getSessionToken(),
  });
  return res?.data || null;
}

export async function setVotingReminder(challengeId, on) {
  const res = await base44.functions.invoke('challengeLifecycle', {
    action: on ? 'notify_me' : 'cancel_notify', challenge_id: challengeId, session_token: getSessionToken(),
  });
  return res?.data || {};
}

/**
 * Time left until `target` (ISO), ticking every second, measured against the
 * server's clock (serverTime from the same answer) so a wrong computer clock
 * does not open voting early or late. done is true at zero.
 */
export function useCountdown(target, serverTime) {
  const offset = useRef(0);
  useEffect(() => {
    if (serverTime) offset.current = new Date(serverTime).getTime() - Date.now();
  }, [serverTime]);
  const compute = () => {
    if (!target) return null;
    const ms = Math.max(0, new Date(target).getTime() - (Date.now() + offset.current));
    const s = Math.floor(ms / 1000);
    return { ms, days: Math.floor(s / 86400), hours: Math.floor((s % 86400) / 3600),
      minutes: Math.floor((s % 3600) / 60), seconds: s % 60, done: ms === 0 };
  };
  const [left, setLeft] = useState(compute);
  useEffect(() => {
    setLeft(compute());
    if (!target) return undefined;
    const t = setInterval(() => setLeft(compute()), 1000);
    return () => clearInterval(t);
  }, [target, serverTime]);
  return left;
}

export const TONE_CLASSES = {
  success: 'bg-emerald-100 text-emerald-800',
  info: 'bg-blue-100 text-blue-800',
  warn: 'bg-amber-100 text-amber-900',
  danger: 'bg-red-100 text-red-800',
  neutral: 'bg-stone-200 text-stone-800',
};
