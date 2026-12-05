import { Toaster } from "@/components/ui/toaster"
import ConsentBanner from "@/components/ConsentBanner"
import { Toaster as SonnerToaster } from "@/components/ui/sonner"
import { QueryClientProvider } from '@tanstack/react-query'
import { queryClientInstance } from '@/lib/query-client'
import { lazy, Suspense } from 'react';
import { BrowserRouter as Router, Route, Routes, Navigate, useLocation } from 'react-router-dom';
import PageErrorBoundary from '@/components/PageErrorBoundary';
import AnimationProvider from '@/components/animations/AnimationProvider';
import RoleGuard from '@/components/RoleGuard';
import ProtectedRoute from '@/components/ProtectedRoute';
const HostAChallenge = lazy(() => import('./pages/HostAChallenge'));
const HostStart = lazy(() => import('./pages/HostStart'));
const HostIdeaWizard = lazy(() => import('./pages/HostIdeaWizard'));
const HostTemplateSelect = lazy(() => import('./pages/HostTemplateSelect'));
const PageNotFound = lazy(() => import('./lib/PageNotFound'));
import { AuthProvider, useAuth } from '@/lib/AuthContext';
import UserNotRegisteredError from '@/components/UserNotRegisteredError';
import ScrollToTop from './components/ScrollToTop';
import Layout from './components/Layout';
import Home from './pages/Home';
const Challenges = lazy(() => import('./pages/Challenges'));
const ChallengeIntro = lazy(() => import('./pages/ChallengeIntro'));
const ChallengeFinalists = lazy(() => import('./pages/ChallengeFinalists'));
const SubmitEntry = lazy(() => import('./pages/SubmitEntry'));
const Leaderboard = lazy(() => import('./pages/Leaderboard'));
const HallOfFame = lazy(() => import('./pages/HallOfFame'));
const ViralChallenge = lazy(() => import('./pages/ViralChallenge'));
const Ecosystem = lazy(() => import('./pages/Ecosystem'));
const About = lazy(() => import('./pages/About'));
import Login from './pages/Login';
const Register = lazy(() => import('./pages/Register'));
const ForgotPassword = lazy(() => import('./pages/ForgotPassword'));
const ResetPassword = lazy(() => import('./pages/ResetPassword'));
const VerifyEmail = lazy(() => import('./pages/VerifyEmail'));
const Profile = lazy(() => import('./pages/Profile'));
const MyEntries = lazy(() => import('./pages/MyEntries'));
const MyApplications = lazy(() => import('./pages/MyApplications'));
const MyVotes = lazy(() => import('./pages/MyVotes'));
const Dashboard = lazy(() => import('./pages/Dashboard'));
const DashboardLegacy = lazy(() => import('./pages/DashboardLegacy'));
const HostChallenge = lazy(() => import('./pages/HostChallenge'));
const PortalManual = lazy(() => import('./pages/PortalManual'));
const TyPlanner = lazy(() => import('./pages/TyPlanner'));
const BecomeJudge = lazy(() => import('./pages/BecomeJudge'));
const SponsorsAndJudges = lazy(() => import('./pages/SponsorsAndJudges'));
const BecomeSponsor = lazy(() => import('./pages/BecomeSponsor'));
const JudgingAdmin = lazy(() => import('./pages/JudgingAdmin'));
const JudgesMasterAdmin = lazy(() => import('./pages/JudgesMasterAdmin'));
const JudgePortal = lazy(() => import('./pages/JudgePortal'));
const JudgeControlRoom = lazy(() => import('./pages/JudgeControlRoom'));
const VoteFraudDashboard = lazy(() => import('./pages/VoteFraudDashboard'));
const AuditWorkspace = lazy(() => import('./pages/AuditWorkspace'));
const Pathways = lazy(() => import('./pages/Pathways'));
const Marketing = lazy(() => import('./pages/Marketing'));
const SponsorPortal = lazy(() => import('./pages/SponsorPortal'));
const Reporting = lazy(() => import('./pages/Reporting'));
const ComingSoon = lazy(() => import('./pages/ComingSoon'));
const ChallengePreview = lazy(() => import('./pages/ChallengePreview'));
const ComplianceGateAdmin = lazy(() => import('./pages/ComplianceGateAdmin'));
const ComplianceRulesAdmin = lazy(() => import('./pages/ComplianceRulesAdmin'));
const CorporateIntake = lazy(() => import('./pages/CorporateIntake'));
const CorporateIntakeAdmin = lazy(() => import('./pages/CorporateIntakeAdmin'));
const PricingCalculator = lazy(() => import('./pages/PricingCalculator'));
const ChallengeEngine = lazy(() => import('./pages/ChallengeEngine'));
const TemplateLibraryAdmin = lazy(() => import('./pages/TemplateLibraryAdmin'));
const RateCardAdmin = lazy(() => import('./pages/RateCardAdmin'));
const ActivityReport = lazy(() => import('./pages/ActivityReport'));
const AdminSnapshot = lazy(() => import('./pages/AdminSnapshot'));

const MyDashboard = lazy(() => import('./pages/MyDashboard'));
const MyProgress = lazy(() => import('./pages/MyProgress'));
const MyPromo = lazy(() => import('./pages/MyPromo'));
const ChallengeCategoryDetail = lazy(() => import('./pages/ChallengeCategoryDetail'));
const PrivacyPolicy = lazy(() => import('./pages/PrivacyPolicy'));
const TermsOfUse = lazy(() => import('./pages/TermsOfUse'));
const CompetitionRules = lazy(() => import('./pages/CompetitionRules'));
const SafetyAndWellbeing = lazy(() => import('./pages/SafetyAndWellbeing'));
const ContactUs = lazy(() => import('./pages/ContactUs'));
const HostApplication = lazy(() => import('./pages/host/HostApplication'));
const HostDashboard = lazy(() => import('./pages/host/HostDashboard'));
const HostWorkspace = lazy(() => import('./pages/host/HostWorkspace'));
const GuardianDashboard = lazy(() => import('./pages/GuardianDashboard'));
const DomainManagement = lazy(() => import('./pages/DomainManagement'));
import SubdomainChallenge from './pages/SubdomainChallenge';
import { getChallengeSubdomain } from '@/lib/subdomainValidation';
import { loginHref } from '@/lib/authReturnTo';
// Add page imports here

/** Shown while a page's code downloads (usually a fraction of a second). */
export function PageLoader() {
  return (
    <div className="flex min-h-[50vh] items-center justify-center" role="status" aria-label="Loading">
      <div className="h-8 w-8 animate-spin rounded-full border-4 border-brand-violet/20 border-t-brand-violet" />
    </div>
  );
}

/** Signed-out visitor on a members' page: sign in, then come straight back. */
function LoginRedirect() {
  const location = useLocation();
  return <Navigate to={loginHref(location.pathname + location.search)} replace />;
}

const AuthenticatedApp = () => {
  const { isLoadingAuth, isLoadingPublicSettings, authError, navigateToLogin, user, isAuthenticated } = useAuth();

  // Show loading spinner while checking app public settings or auth
  if (isLoadingPublicSettings || isLoadingAuth) {
    return (
      <div className="fixed inset-0 flex items-center justify-center">
        <div className="w-8 h-8 border-4 border-slate-200 border-t-slate-800 rounded-full animate-spin"></div>
      </div>
    );
  }

  // Handle authentication errors
  if (authError) {
    if (authError.type === 'user_not_registered') {
      return <UserNotRegisteredError />;
    } else if (authError.type === 'auth_required') {
      // Redirect to the in-app login page — unless we're already on an auth
      // route (otherwise we'd loop). On an auth route, fall through and render
      // the routes so the login / forgot / reset page shows.
      const p = window.location.pathname;
      const authRoutes = ['/login', '/register', '/forgot-password', '/reset-password', '/auth'];
      if (!authRoutes.includes(p)) {
        navigateToLogin();
        return null;
      }
    }
  }

  // No separate age page: the date of birth is asked on Create account and on
  // the entry form, and the server records it from whichever comes first.

  // Challenge subdomain routing: on e.g. dance.53challenges.com, "/" shows that
  // challenge instead of the homepage. Only the "/" route changes — returning
  // early here instead would stop <Routes> rendering at all, which made every
  // in-app link on a subdomain inert, including Enter Challenge and Vote.
  const subdomainSlug = getChallengeSubdomain();

  // Render the main app
  // Pages are separate chunks, fetched when first opened (only the home page
  // and the layout are in the first download). Pages inside the layout get
  // their own loading boundary there, so the navigation stays on screen.
  return (
    <Suspense fallback={<PageLoader />}>
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route path="/register" element={<Register />} />
      <Route path="/forgot-password" element={<ForgotPassword />} />
      <Route path="/reset-password" element={<ResetPassword />} />
      {/* Reset emails link to /auth?mode=reset&token=... */}
      <Route path="/auth" element={<ResetPassword />} />
      <Route path="/verify-email" element={<VerifyEmail />} />
      <Route element={<Layout />}>
        <Route path="/" element={subdomainSlug ? <SubdomainChallenge slug={subdomainSlug} /> : <Home />} />
        <Route path="/challenges" element={<Challenges />} />
        <Route path="/challenges/category/:slug" element={<ChallengeCategoryDetail />} />
        <Route path="/challenges/:id" element={<ChallengeIntro />} />
        <Route path="/challenges/:id/vote" element={<ChallengeFinalists />} />
        <Route path="/challenges/:id/submit" element={<SubmitEntry />} />
        <Route path="/leaderboard" element={<Leaderboard />} />
        <Route path="/hall-of-fame" element={<HallOfFame />} />
        <Route path="/53-seconds/:slug" element={<ViralChallenge />} />
        <Route path="/ecosystem" element={<Ecosystem />} />
        <Route path="/about" element={<About />} />
        <Route element={<ProtectedRoute unauthenticatedElement={<LoginRedirect />} />}>
          <Route path="/profile" element={<Profile />} />
          <Route path="/my-entries" element={<MyEntries />} />
          <Route path="/my-requests" element={<MyApplications />} />
          <Route path="/my-progress" element={<MyProgress />} />
          <Route path="/my-promo" element={<MyPromo />} />
          <Route path="/my-votes" element={<MyVotes />} />
          <Route path="/guardian" element={<GuardianDashboard />} />
          <Route path="/host-dashboard" element={<HostDashboard />} />
          <Route path="/host-workspace/:id" element={<HostWorkspace />} />
          <Route path="/judge-portal" element={<JudgePortal />} />
          <Route path="/judge" element={<JudgeControlRoom />} />
          <Route path="/sponsor-portal" element={<SponsorPortal />} />
          <Route path="/my-dashboard" element={<MyDashboard />} />
        </Route>
        <Route path="/corporate-intake" element={<CorporateIntake />} />
        <Route path="/pricing-calculator" element={<PricingCalculator />} />
        <Route path="/host-start" element={<HostStart />} />
        <Route path="/host-idea" element={<HostIdeaWizard />} />
        <Route path="/host-templates" element={<HostTemplateSelect />} />
        <Route path="/host-a-challenge" element={<HostAChallenge />} />
        <Route path="/host-a-challenge/enquiry" element={<HostChallenge />} />
        <Route path="/host-apply" element={<HostApplication />} />
        <Route path="/my-challenge-proposals" element={<Navigate to="/host-dashboard" replace />} />
        <Route path="/run-a-challenge" element={<Navigate to="/host-a-challenge" replace />} />
        <Route path="/sponsors-and-judges" element={<SponsorsAndJudges />} />
        <Route path="/become-a-judge" element={<BecomeJudge />} />
        <Route path="/pathways" element={<Pathways />} />
        <Route path="/become-a-sponsor" element={<BecomeSponsor />} />
        <Route path="/become-sponsor" element={<Navigate to="/become-a-sponsor" replace />} />
        <Route element={<RoleGuard message="The Challenge Engine is available to 53 Challenges administrators only." />}>
          <Route path="/dashboard" element={<Dashboard />} />
          <Route path="/DashboardLegacy" element={<DashboardLegacy />} />
          <Route path="/challenge-engine" element={<ChallengeEngine />} />
          <Route path="/template-library" element={<TemplateLibraryAdmin />} />
          <Route path="/corporate-intake-admin" element={<CorporateIntakeAdmin />} />
          <Route path="/compliance-gate" element={<ComplianceGateAdmin />} />
          <Route path="/compliance-rules" element={<ComplianceRulesAdmin />} />
          <Route path="/judging" element={<JudgingAdmin />} />
          <Route path="/judges-master" element={<JudgesMasterAdmin />} />
          <Route path="/vote-fraud" element={<VoteFraudDashboard />} />
          <Route path="/reporting" element={<Reporting />} />
          <Route path="/activity-report" element={<ActivityReport />} />
          <Route path="/admin-snapshot" element={<AdminSnapshot />} />
          <Route path="/marketing" element={<Marketing />} />
          <Route path="/rate-card-admin" element={<RateCardAdmin />} />
          <Route path="/audit" element={<AuditWorkspace />} />
          <Route path="/ty" element={<TyPlanner />} />
          <Route path="/domain-management" element={<DomainManagement />} />
        </Route>
        <Route path="/coming-soon" element={<ComingSoon />} />
        <Route path="/coming-soon/:id" element={<ChallengePreview />} />
        <Route path="/privacy-policy" element={<PrivacyPolicy />} />
        <Route path="/terms-of-use" element={<TermsOfUse />} />
        <Route path="/competition-rules" element={<CompetitionRules />} />
        <Route path="/safety-and-wellbeing" element={<SafetyAndWellbeing />} />
        <Route path="/contact-us" element={<ContactUs />} />
        <Route path="/manual" element={<PortalManual />} />
      </Route>
      <Route path="*" element={<PageNotFound />} />
    </Routes>
    </Suspense>
  );
};


// A crash on one page shows its error instead of a blank screen, and moving
// to another page starts fresh.
function KeyedErrorBoundary({ children }) {
  const { pathname } = useLocation();
  return <PageErrorBoundary key={pathname}>{children}</PageErrorBoundary>;
}

function App() {

  return (
    <AuthProvider>
      <QueryClientProvider client={queryClientInstance}>
        <Router>
          <ScrollToTop />
          <AnimationProvider>
            <KeyedErrorBoundary>
              <AuthenticatedApp />
            </KeyedErrorBoundary>
          </AnimationProvider>
          <ConsentBanner />
        </Router>
        <Toaster />
        <SonnerToaster />
      </QueryClientProvider>
    </AuthProvider>
  )
}

export default App