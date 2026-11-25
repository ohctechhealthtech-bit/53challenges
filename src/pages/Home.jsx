import { Fragment } from 'react';
import HeroLanding from '@/components/landing/HeroLanding';
import LiveStats from '@/components/landing/LiveStats';
import ChooseAdventure from '@/components/landing/ChooseAdventure';
import FeaturedChallenges from '@/components/landing/FeaturedChallenges';
import CategoryCards from '@/components/landing/CategoryCards';
import RealReactions from '@/components/landing/RealReactions';
import HowItWorks from '@/components/landing/HowItWorks';
import HallOfFameStrip from '@/components/landing/HallOfFameStrip';
import AnnouncementBanner from '@/components/landing/AnnouncementBanner';
import ViralSection from '@/components/viral/ViralSection';
import StatePartnerSection from '@/components/home/StatePartnerSection';
import { FadeUp } from '@/components/animations/entrance';
import { useHomeChallenges } from '@/components/landing/useHomeData';
import { useChampions } from '@/hooks/useChampions';
import { useHomepageSettings } from '@/lib/homepageSettings';

/**
 * 53 Challenges home page.
 *
 * Alternates dark (brand deep purple) and light (soft white) sections. Every
 * number, card and entry comes from live records: the challenge list is
 * fetched once and shared, champions come from the same source as the Hall
 * of Fame page, and entries from the moderated latest-entries feed. Section
 * order and visibility, hero text and media, and the announcement are set in
 * Admin > Branding > Homepage.
 */
export default function Home() {
  const settings = useHomepageSettings();
  const { challenges, loading, error } = useHomeChallenges();
  const { winners, loading: winnersLoading } = useChampions();

  const SECTIONS = {
    stats: () => <LiveStats challenges={challenges} error={error} winners={winners} />,
    adventure: () => <ChooseAdventure />,
    featured: () => <FeaturedChallenges challenges={challenges} loading={loading} />,
    viral: () => <ViralSection featuredOnly signature />,
    categories: () => <CategoryCards />,
    reactions: () => <RealReactions challenges={challenges} />,
    how: () => <HowItWorks />,
    fame: () => <HallOfFameStrip winners={winners} loading={winnersLoading} />,
    partner: () => (
      <section className="bg-brand-mist py-10">
        <FadeUp><StatePartnerSection /></FadeUp>
      </section>
    ),
  };

  return (
    <div className="font-sans">
      <AnnouncementBanner text={settings.announcement} link={settings.announcementLink} />
      <HeroLanding settings={settings} challenges={challenges} />
      {settings.sections.filter((s) => s.visible && SECTIONS[s.key]).map((s) => (
        <Fragment key={s.key}>{SECTIONS[s.key]()}</Fragment>
      ))}
    </div>
  );
}
