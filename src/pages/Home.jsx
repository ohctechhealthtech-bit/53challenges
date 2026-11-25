import { Fragment } from 'react';
import HeroVideo from '@/components/landing/HeroVideo';
import KeywordStrip from '@/components/landing/KeywordStrip';
import ChooseAdventure from '@/components/landing/ChooseAdventure';
import FeaturedChallenges from '@/components/landing/FeaturedChallenges';
import CategoryCards from '@/components/landing/CategoryCards';
import RealReactions from '@/components/landing/RealReactions';
import RewardsSection from '@/components/landing/RewardsSection';
import HowItWorks from '@/components/landing/HowItWorks';
import HallOfFameStrip from '@/components/landing/HallOfFameStrip';
import HostSponsorBand from '@/components/landing/HostSponsorBand';
import AnnouncementBanner from '@/components/landing/AnnouncementBanner';
import ViralSection from '@/components/viral/ViralSection';
import StatePartnerSection from '@/components/home/StatePartnerSection';
import { FadeUp } from '@/components/animations/entrance';
import { useHomeChallenges } from '@/components/landing/useHomeData';
import { useChampions } from '@/hooks/useChampions';
import { useHomepageSettings } from '@/lib/homepageSettings';


/**
 * 53 Challenges home page: bright and playful, with selected deep-indigo
 * bands for contrast. Every number, card and entry comes from live records.
 * Section order and visibility, hero words and media, and the announcement
 * are set in Admin > Branding > Homepage.
 */
export default function Home() {
  const settings = useHomepageSettings();
  const { challenges, loading } = useHomeChallenges();
  const { winners, loading: winnersLoading } = useChampions();

  const SECTIONS = {
    featured: () => <FeaturedChallenges challenges={challenges} loading={loading} />,
    viral: () => <ViralSection featuredOnly signature />,
    categories: () => <CategoryCards />,
    reactions: () => <RealReactions challenges={challenges} />,
    rewards: () => <RewardsSection challenges={challenges} />,
    fame: () => <HallOfFameStrip winners={winners} loading={winnersLoading} />,
    how: () => <HowItWorks />,
    host: () => <HostSponsorBand />,
    adventure: () => <ChooseAdventure />,
    partner: () => (
      <section className="bg-brand-cloud py-10">
        <FadeUp><StatePartnerSection /></FadeUp>
      </section>
    ),
  };

  const shown = settings.sections.filter((s) => s.visible && SECTIONS[s.key]);

  return (
    <div className="bg-brand-cloud font-sans text-brand-indigo">
      <AnnouncementBanner text={settings.announcement} link={settings.announcementLink} />
      <HeroVideo settings={settings} challenges={challenges} />
      <KeywordStrip />
      {/* Light sections begin and end on Cloud White; coloured ones draw
          their own curved edges, so a section that hides takes them along. */}
      {shown.map((s) => <Fragment key={s.key}>{SECTIONS[s.key]()}</Fragment>)}
    </div>
  );
}
