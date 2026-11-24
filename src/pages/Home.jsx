import React from "react";
import { Link } from "react-router-dom";
import {
  Trophy,
  Users,
  Landmark,
  ChevronRight,
} from "lucide-react";
import FeaturedChallengesGrid from "@/components/home/FeaturedChallengesGrid";
import ActiveChallengeBanner from "@/components/challenges/ActiveChallengeBanner";
import StatePartnerSection from "@/components/home/StatePartnerSection";
import ActivityGrid from "@/components/home/ActivityGrid";
import AnimatedSection from "@/components/animations/AnimatedSection";
import { FadeUp, SlideIn, Stagger, StaggerItem, Letters } from "@/components/animations/entrance";
import { TiltCard } from "@/components/animations/interactive";


/**
 * 53 Challenges — Home Page
 * Dark-themed landing page matching the brand design.
 */

// Brand colours
const RED = "#ff3b3b";
const TEAL = "#00d1c1";
const GOLD = "#ffce54";
const NAVY = "#ffffff";
const PANEL = "#f1f5f9";

const PARTICIPATE = [
  { icon: Trophy, color: RED, title: "Compete", sub: "Find your challenge", to: "/challenges", bg: "#fef2f2", border: "#fecaca" },
  { icon: Users, color: TEAL, title: "Watch & Vote", sub: "Support creators", to: "/challenges?phase=vote", bg: "#f0fdfa", border: "#99f6e4" },
  { icon: Landmark, color: GOLD, title: "Host or Sponsor", sub: "Run a challenge", to: "/run-a-challenge", bg: "#fffbeb", border: "#fde68a" },
];

const LEADERBOARD = [
  { rank: 1, state: "VIC", pts: "12,450 pts", highlight: GOLD },
  { rank: 2, state: "NSW", pts: "10,215 pts" },
  { rank: 3, state: "QLD", pts: "8,760 pts", highlight: "#B06A3B" },
];

const PARTNER = [
  {
    icon: Trophy,
    color: RED,
    title: "Sponsor a Challenge",
    body: "Align your brand with purpose and communities Australia-wide.",
    link: "Explore Sponsorships",
    linkColor: RED,
    to: "/run-a-challenge",
  },
  {
    icon: () => <span className="text-white text-xl">⚑</span>,
    color: TEAL,
    title: "Host a Challenge",
    body: "Run your own competition with our trusted platform and support.",
    link: "Learn More",
    linkColor: TEAL,
    to: "/host-a-challenge",
  },
  {
    icon: Users,
    color: GOLD,
    title: "Managed by 53",
    body: "We manage it all—promotion, entries, judging and engagement.",
    link: "Request a Proposal",
    linkColor: GOLD,
    to: "/run-a-challenge",
  },
];

export default function Home() {
  return (
    <div className="font-sans text-slate-900" style={{ backgroundColor: NAVY }}>
      <style>{[
        // Special color glow effect on cards
        "@keyframes c53ColorGlow { 0% { box-shadow: 0 0 0 0 rgba(255,59,59,0); } 50% { box-shadow: 0 0 24px 4px rgba(255,59,59,0.25); } 100% { box-shadow: 0 12px 32px -8px rgba(255,59,59,0.3); } }",
        ".c53-glow-card { transition: transform 0.35s cubic-bezier(0.22,1,0.36,1), box-shadow 0.35s ease, border-color 0.35s ease; }",
        ".c53-glow-card:hover { transform: translateY(-6px); animation: c53ColorGlow 0.6s ease forwards; }",
        // Gradient shimmer border
        "@keyframes c53Shimmer { 0% { background-position: 0% 50%; } 100% { background-position: 200% 50%; } }",
        ".c53-shimmer-text { background: linear-gradient(90deg, #ff3b3b, #00d1c1, #ffce54, #ff3b3b); background-size: 200% auto; -webkit-background-clip: text; background-clip: text; color: transparent; animation: c53Shimmer 4s linear infinite; }",
        // Button micro-interactions (scale + shadow lift on hover, depress on active)
        ".c53-btn-primary { transition: transform 0.25s cubic-bezier(0.22,1,0.36,1), box-shadow 0.25s ease, filter 0.25s ease; box-shadow: 0 10px 24px -8px rgba(255,59,59,0.5); }",
        ".c53-btn-primary:hover { transform: translateY(-2px) scale(1.02); box-shadow: 0 16px 32px -8px rgba(255,59,59,0.6); filter: brightness(1.05); }",
        ".c53-btn-primary:active { transform: translateY(0) scale(0.98); }",
        ".c53-btn-ghost { transition: transform 0.25s cubic-bezier(0.22,1,0.36,1), background-color 0.25s ease, border-color 0.25s ease; }",
        ".c53-btn-ghost:hover { transform: translateY(-2px); background-color: rgba(255,255,255,0.12); border-color: rgba(255,255,255,0.5); }",
        ".c53-btn-ghost:active { transform: translateY(0) scale(0.98); }",
        // Card image zoom on hover (applies to any .c53-zoom-img container)
        ".c53-zoom-img img { transition: transform 0.3s cubic-bezier(0.22,1,0.36,1); }",
        ".c53-zoom-img:hover img { transform: scale(1.06); }",
        // Icon micro-interaction — subtle rotate on hover
        ".c53-icon-hover { transition: transform 0.3s cubic-bezier(0.34,1.56,0.64,1); }",
        ".c53-icon-hover:hover { transform: rotate(-8deg) scale(1.12); }",
        "html.c53-motion-off .c53-glow-card:hover, html.c53-motion-off .c53-btn-primary:hover, html.c53-motion-off .c53-btn-ghost:hover, html.c53-motion-off .c53-zoom-img:hover img, html.c53-motion-off .c53-icon-hover:hover { transform: none !important; animation: none !important; } html.c53-motion-off .c53-shimmer-text { animation: none !important; }",
        "@media (prefers-reduced-motion: reduce) { .c53-glow-card:hover, .c53-btn-primary:hover, .c53-btn-ghost:hover, .c53-zoom-img:hover img, .c53-icon-hover:hover { transform: none !important; animation: none !important; } .c53-shimmer-text { animation: none !important; } }",
      ].join("\n")}</style>

      {/* ===================== ACTIVE CHALLENGE BANNER ===================== */}
      <ActiveChallengeBanner />

      {/* ===================== SERVICE CARDS ===================== */}
      <section className="border-t border-slate-200">
        <div className="mx-auto max-w-7xl px-4 py-3 sm:px-6 sm:py-4">
          <Stagger className="grid grid-cols-1 gap-3 md:grid-cols-3">
            {PARTICIPATE.map((p) => {
              const Icon = p.icon;
              return (
                <StaggerItem key={p.title}>
                <TiltCard max={4}>
                <Link
                  key={p.title}
                  to={p.to}
                  style={{ backgroundColor: p.bg, borderColor: p.border }}
                  className="c53-glow-card group flex items-center gap-4 rounded-2xl border px-5 py-4"
                >
                  <span
                    style={{ backgroundColor: p.color }}
                    className="c53-icon-hover flex h-12 w-12 shrink-0 items-center justify-center rounded-full"
                  >
                    <Icon size={22} className="c53-icon-wiggle text-white" />
                  </span>
                  <div>
                    <p className="font-bold text-slate-900">{p.title}</p>
                    <span className="flex items-center text-sm text-slate-500">
                      {p.sub} <ChevronRight size={14} />
                    </span>
                  </div>
                </Link>
                </TiltCard>
                </StaggerItem>
              );
            })}
          </Stagger>
        </div>
      </section>

      {/* ===================== FEATURED + ACTIVITY (energetic background) ===================== */}
      <AnimatedSection page="home" tone="light">
      <section className="mx-auto max-w-7xl px-4 py-3 sm:px-6 sm:py-4">
        <SlideIn direction="left" className="mb-3 flex items-end justify-between">
          <h2 className="text-2xl font-extrabold tracking-tight text-slate-900 sm:text-3xl">
            <Letters text="Featured" /> <span className="c53-shimmer-text">challenges</span>
          </h2>
          <Link
            to="/challenges"
            className="arrow-nudge flex items-center gap-1 text-sm font-semibold text-slate-600 transition hover:text-slate-900"
          >
            View all <ChevronRight size={16} />
          </Link>
        </SlideIn>
        <FadeUp delay={0.1}>
          <FeaturedChallengesGrid />
        </FadeUp>
      </section>

      {/* ===================== EXPLORE BY ACTIVITY ===================== */}
      <section className="mx-auto max-w-7xl px-4 pb-4 sm:px-6 sm:pb-5">
        <SlideIn direction="right">
          <h2 className="mb-2 text-xl font-extrabold tracking-tight text-slate-900 sm:mb-3 sm:text-2xl">
            Explore by <span className="c53-shimmer-text">activity</span>
          </h2>
        </SlideIn>
        <FadeUp>
          <ActivityGrid />
        </FadeUp>
      </section>
      </AnimatedSection>

      {/* ===================== LEADERBOARD + PARTNER (combined) ===================== */}
      <AnimatedSection page="home" effect="SoftAurora" tone="light">
        <FadeUp>
          <StatePartnerSection />
        </FadeUp>
      </AnimatedSection>

    </div>
  );
}