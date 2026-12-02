import TrustPageLayout from '@/components/TrustPageLayout';
import { ScrollProgress } from '@/components/animations/ambient';
import { reopenConsent } from '@/lib/consent';

const H = ({ children }) => <h2 className="font-heading text-lg font-bold text-foreground">{children}</h2>;

export default function PrivacyPolicy() {
  return (
    <>
      <ScrollProgress />
      <TrustPageLayout
        title="Privacy Policy"
        subtitle="What we collect, why, who we share it with, and the choices you have."
        lastUpdated="26 November 2026"
      >
        <div className="space-y-6 text-sm leading-relaxed text-muted-foreground">
          <section>
            <H>1. Who we are</H>
            <p className="mt-2">
              53 Challenges runs online skills challenges in Australia: people enter work, the public votes,
              and independent judges score. This policy covers the 53challenges.com website and its
              services. Questions or requests: <a className="text-primary underline" href="mailto:hello@53challenges.com">hello@53challenges.com</a>.
            </p>
          </section>

          <section>
            <H>2. What we collect</H>
            <ul className="mt-2 list-disc space-y-1 pl-5">
              <li><b>Account:</b> your name, email address, a password (stored only as a one-way hash) and your date of birth, which we use to check you are 16 or over. If you sign in with Google, Google tells us your name and verified email address.</li>
              <li><b>Entries:</b> the work you submit, its title and description, your name, state and town or city, your date of birth (to place you in the right age division), and, only if you choose the NDIS division, your NDIS eligibility reference.</li>
              <li><b>Parents and guardians:</b> for entrants under 18, the guardian&rsquo;s name, relationship, email, mobile and address, and their consent.</li>
              <li><b>Votes:</b> which entries you voted for, so each person votes once.</li>
              <li><b>Hosts, sponsors and judges:</b> organisation and contact details, challenge proposals, invoices, and any files you send with a judge application.</li>
              <li><b>Payments:</b> handled by Stripe. We receive the payment result and amount; we never see or store your card number.</li>
              <li><b>Messages:</b> what you send us through contact forms or email.</li>
              <li><b>Site usage, only if you agree:</b> pages visited and device type. Nothing is measured until you choose &ldquo;Accept&rdquo;, and nothing is measured on sign-in, account, entry or payment pages.</li>
            </ul>
            <p className="mt-2">
              Photos you upload have their hidden metadata (such as the GPS location where they were taken)
              removed in your browser before they are sent.
            </p>
          </section>

          <section>
            <H>3. Why we use it</H>
            <ul className="mt-2 list-disc space-y-1 pl-5">
              <li>To run challenges: accept entries, check eligibility and age, count votes, judge and announce results, and pay prizes.</li>
              <li>To protect children: to require guardian approval before an entry by someone under 18 is shown, and to stop people under 16 creating their own account.</li>
              <li>To prevent fraud, such as duplicate voting or entries.</li>
              <li>To contact you about your account, entries, votes, applications and results.</li>
              <li>With your agreement only, to understand how the site is used and improve it.</li>
            </ul>
          </section>

          <section>
            <H>4. What is shown publicly</H>
            <p className="mt-2">
              Approved entries are public: the work, its title and description, the entrant&rsquo;s name, and
              their state and town. For anyone under 18, only a first name and state are shown, and the entry is
              not shown at all until a parent or guardian has approved it. Email addresses, dates of birth,
              guardian details and NDIS references are never shown publicly.
            </p>
          </section>

          <section>
            <H>5. Who we share it with</H>
            <p className="mt-2">We do not sell personal information. We share it only as needed with:</p>
            <ul className="mt-2 list-disc space-y-1 pl-5">
              <li><b>Judges and auditors</b>, who see entries to score and check results (judges see an age bracket, not a date of birth).</li>
              <li><b>Challenge hosts and partner sites</b> for challenges they run: an entry to a challenge run on a partner site is sent to that site, with the entrant&rsquo;s name and email, any NDIS reference given and, for under-18s, the guardian&rsquo;s name and email (not their address or mobile).</li>
              <li><b>Service providers</b> that run parts of the site for us: Base44 (storage of some images and files uploaded before December 2026), Stripe (payments), Amazon Web Services (email delivery), Google (only if you use &ldquo;Continue with Google&rdquo;), and Anthropic (AI tools our team uses to help design challenges from host proposals).</li>
              <li>Authorities, where the law requires it.</li>
            </ul>
          </section>

          <section>
            <H>6. Information stored overseas</H>
            <p className="mt-2">
              Some of the service providers above store or process information outside Australia, including in
              the United States. We choose providers that protect personal information and remain responsible
              for how it is handled.
            </p>
          </section>

          <section>
            <H>7. How long we keep it</H>
            <p className="mt-2">
              We keep personal information while your account is active and for as long as needed to run the
              challenges you took part in, resolve disputes and meet legal and tax obligations. You can ask us to
              delete it sooner (see below).
            </p>
          </section>

          <section>
            <H>8. Your choices and rights</H>
            <ul className="mt-2 list-disc space-y-1 pl-5">
              <li>Ask for a copy of your information, ask us to correct it, or ask us to delete your account and entries: email <a className="text-primary underline" href="mailto:hello@53challenges.com">hello@53challenges.com</a>. Parents and guardians can do this for their child.</li>
              <li>A guardian can revoke consent for a child&rsquo;s entry at any time from the guardian page; the entry is then hidden.</li>
              <li>Change your site-usage choice at any time: <button type="button" onClick={reopenConsent} className="text-primary underline">Privacy choices</button>.</li>
              <li>If you are unhappy with how we handled your information, contact us first. You can also complain to the Office of the Australian Information Commissioner (<a className="text-primary underline" href="https://www.oaic.gov.au" target="_blank" rel="noopener noreferrer">oaic.gov.au</a>).</li>
            </ul>
          </section>

          <section>
            <H>9. Children</H>
            <p className="mt-2">
              People under 16 cannot create their own account; a parent or guardian takes part on their behalf.
              Entries by anyone under 18 need a parent or guardian&rsquo;s details and approval, and are shown
              with a first name only. We collect only what is needed to run the challenge safely.
            </p>
          </section>

          <section>
            <H>10. Security</H>
            <p className="mt-2">
              The site uses encrypted connections (HTTPS), passwords are stored only as one-way hashes, card
              payments are handled entirely by Stripe, and access to personal information is limited to the
              people who need it. If a data breach is likely to cause serious harm, we will tell the people
              affected.
            </p>
          </section>

          <section>
            <H>11. Changes</H>
            <p className="mt-2">We will update this page when our practices change and show the date at the top.</p>
          </section>
        </div>
      </TrustPageLayout>
    </>
  );
}
