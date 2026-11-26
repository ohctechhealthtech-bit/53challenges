import { Suspense } from 'react';
import { Outlet, useLocation } from 'react-router-dom';
import { AnimatePresence } from 'framer-motion';
import Navbar from './Navbar';
import Footer from './Footer';
import ScrollToTop from './ScrollToTop';
import PageTransition from '@/components/motion/PageTransition';
import ThemeApplier from '@/components/ThemeApplier';

// Forms, applications, account pages, dashboards and admin screens use the
// light theme (white cards on Cloud White); the public showcase pages keep
// their own designs.
const LIGHT_ROUTES = [
  /^\/challenges\/[^/]+\/submit/,
  /^\/(profile|my-entries|my-requests|my-progress|my-promo|my-votes|my-dashboard|guardian)(\/|$)/,
  /^\/(host-dashboard|host-workspace|host-start|host-idea|host-templates|host-apply)(\/|$)/,
  /^\/host-a-challenge\/enquiry/,
  /^\/(judge-portal|judge|sponsor-portal|become-a-judge|corporate-intake|pricing-calculator|contact-us|manual)(\/|$)/,
  /^\/(dashboard|DashboardLegacy|challenge-engine|template-library|corporate-intake-admin|compliance-gate|compliance-rules|judging|judges-master|vote-fraud|reporting|activity-report|admin-snapshot|marketing|rate-card-admin|audit|ty|domain-management)(\/|$)/,
];
export const isLightRoute = (path) => LIGHT_ROUTES.some((r) => r.test(path));

// `children` is used by the challenge-subdomain page, which renders outside the
// router's route tree and would otherwise get no navbar or footer. Route usage
// passes nothing and keeps using <Outlet />.
export default function Layout({ children }) {
  const location = useLocation();
  return (
    <div className="flex min-h-screen flex-col">
      <ThemeApplier />
      <ScrollToTop />
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:absolute focus:left-4 focus:top-4 focus:z-[100] focus:rounded-lg focus:bg-primary focus:px-4 focus:py-2 focus:text-sm focus:font-bold focus:text-primary-foreground"
      >
        Skip to main content
      </a>
      <Navbar />
      <main id="main-content" tabIndex={-1} className={`flex-1 ${isLightRoute(location.pathname) ? 'theme-light' : ''}`}>
        <AnimatePresence mode="wait">
          <PageTransition key={location.pathname}>
            <Suspense fallback={<div className="flex min-h-[50vh] items-center justify-center" role="status" aria-label="Loading"><div className="h-8 w-8 animate-spin rounded-full border-4 border-brand-violet/20 border-t-brand-violet" /></div>}>
              {children ?? <Outlet />}
            </Suspense>
          </PageTransition>
        </AnimatePresence>
      </main>
      <Footer />
    </div>
  );
}