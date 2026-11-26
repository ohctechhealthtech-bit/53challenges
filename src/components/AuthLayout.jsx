import React, { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { Heart, Trophy, Gamepad2 } from "lucide-react";
import Logo from "@/components/Logo";
import SmartImg from "@/components/SmartImg";
import { useHomepageSettings } from "@/lib/homepageSettings";
import { challengeApi } from "@/lib/challengeApi";
import { challengePhase } from "@/lib/challenges-data";

/** A real photo for the sign-in pages: the admin's homepage photo, else a live challenge's cover. */
function useAuthMedia() {
  const settings = useHomepageSettings();
  const [challenge, setChallenge] = useState(null);
  useEffect(() => {
    let alive = true;
    challengeApi.listChallenges({ status: "active", limit: 200 })
      .then((r) => {
        const list = (r?.challenges || []).filter((c) => c.cover_image);
        const open = list.find((c) => ["submit", "vote"].includes(challengePhase(c)));
        if (alive) setChallenge(open || list[0] || null);
      })
      .catch(() => {});
    return () => { alive = false; };
  }, []);
  const reduced = typeof window !== "undefined" && window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
  return {
    video: !reduced ? settings.video : "",
    image: settings.image || challenge?.cover_image || "",
    challenge: settings.image ? null : challenge,
  };
}

/**
 * Sign-in, create account, verify and password pages: a bright, challenge-led
 * frame. A photo (or the homepage video, muted) of people taking part on the
 * left, and the form on a white card. Phones get a photo strip on top.
 */
export default function AuthLayout({ icon: Icon, title, subtitle, footer, children }) {
  const media = useAuthMedia();
  const picture = media.video ? (
    <video src={media.video} poster={media.image || undefined} autoPlay muted loop playsInline className="absolute inset-0 h-full w-full object-cover" aria-hidden="true" />
  ) : media.image ? (
    <SmartImg width={1280} loading="eager" src={media.image} alt="" className="absolute inset-0 h-full w-full object-cover" />
  ) : null;

  return (
    <div className="theme-light min-h-screen lg:grid lg:grid-cols-[minmax(0,1.05fr)_minmax(0,1fr)]">
      {/* Media panel (wide screens) */}
      <aside className="relative hidden overflow-hidden bg-gradient-to-br from-brand-blue via-brand-violet to-brand-pink lg:block" aria-label="53 Challenges">
        {picture}
        <div className="absolute inset-0 bg-gradient-to-t from-brand-indigo/85 via-brand-indigo/20 to-brand-indigo/10" aria-hidden="true" />
        <div className="relative flex h-full flex-col justify-between p-10 text-white xl:p-14">
          <Link to="/" aria-label="53 Challenges home" className="w-fit rounded-2xl bg-white/90 px-3 py-2 shadow-lg backdrop-blur">
            <Logo className="h-12 w-auto" />
          </Link>
          <div>
            <p className="font-heading text-5xl font-black leading-[0.95] tracking-tight xl:text-6xl">
              <span className="text-[#7FA6FF]">READY.</span> <span className="text-[#FF8FB0]">SET.</span><br /><span className="text-brand-yellow">PLAY!</span>
            </p>
            <p className="mt-4 max-w-md text-lg text-white/90">Big laughs. Real challenges. Amazing rewards.</p>
            <ul className="mt-6 flex flex-wrap gap-2 text-sm font-bold">
              <li className="inline-flex items-center gap-2 rounded-full bg-white/15 px-3.5 py-2 backdrop-blur"><Gamepad2 className="h-4 w-4 text-brand-yellow" /> Enter challenges</li>
              <li className="inline-flex items-center gap-2 rounded-full bg-white/15 px-3.5 py-2 backdrop-blur"><Heart className="h-4 w-4 text-brand-pink" /> Vote for favourites</li>
              <li className="inline-flex items-center gap-2 rounded-full bg-white/15 px-3.5 py-2 backdrop-blur"><Trophy className="h-4 w-4 text-brand-yellow" /> Win and celebrate</li>
            </ul>
            {media.challenge && (
              <p className="mt-6 text-sm text-white/80">Playing now: <span className="font-bold text-white">{media.challenge.theme || media.challenge.title}</span></p>
            )}
          </div>
        </div>
      </aside>

      {/* Form side */}
      <main className="flex min-h-screen flex-col bg-[radial-gradient(70%_50%_at_100%_0%,rgba(116,61,224,0.10),transparent_70%),radial-gradient(60%_50%_at_0%_100%,rgba(255,79,129,0.08),transparent_70%)] lg:min-h-0">
        {/* Phones: a photo strip with the logo */}
        <div className="relative h-40 overflow-hidden bg-gradient-to-br from-brand-blue via-brand-violet to-brand-pink lg:hidden">
          {picture}
          <div className="absolute inset-0 bg-gradient-to-t from-brand-indigo/70 to-transparent" aria-hidden="true" />
          <Link to="/" aria-label="53 Challenges home" className="absolute left-4 top-4 rounded-xl bg-white/90 px-2.5 py-1.5 shadow">
            <Logo className="h-9 w-auto" />
          </Link>
          <p className="absolute bottom-3 left-4 font-heading text-2xl font-black text-white">READY. SET. <span className="text-brand-yellow">PLAY!</span></p>
        </div>

        <div className="flex flex-1 items-center justify-center px-4 py-8 sm:px-8 lg:py-12">
          <div className="w-full max-w-md">
            <div className="mb-6 text-center lg:text-left">
              {Icon && (
                <span className="mb-4 inline-grid h-12 w-12 place-items-center rounded-2xl bg-gradient-to-br from-brand-blue to-brand-violet text-white shadow-[0_12px_24px_-10px_rgba(116,61,224,0.7)]">
                  <Icon className="h-6 w-6" aria-hidden="true" />
                </span>
              )}
              <h1 className="font-heading text-3xl font-extrabold tracking-tight text-foreground">{title}</h1>
              {subtitle && <p className="mt-2 text-muted-foreground">{subtitle}</p>}
            </div>
            <div className="rounded-3xl border border-border bg-card p-6 shadow-[0_24px_60px_-30px_rgba(23,32,68,0.35)] sm:p-8">
              {children}
            </div>
            {footer && <p className="mt-6 text-center text-sm text-muted-foreground">{footer}</p>}
          </div>
        </div>
      </main>
    </div>
  );
}
