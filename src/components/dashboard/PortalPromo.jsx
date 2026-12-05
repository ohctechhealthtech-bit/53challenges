import { GraduationCap, Image as ImageIcon, ExternalLink } from 'lucide-react';
import { SITE_CONFIG } from '@/lib/siteConfig';

// 53 Classes runs on its own site and database now, so the dashboard only
// points to it: one slim banner each, no class data.
const PORTALS = [
  {
    name: 'Learn the craft at 53 Classes',
    body: 'Live and online classes taught by working creatives.',
    cta: 'Visit 53classes.com',
    href: SITE_CONFIG.classesDomain,
    icon: GraduationCap,
    color: '#0a8882',
  },
  {
    name: 'Show your work in 53 Gallery',
    body: 'See what creators across Australia are making.',
    cta: 'Visit the gallery',
    href: SITE_CONFIG.galleryDomain,
    icon: ImageIcon,
    color: '#7c3aed',
  },
];

/** Slim links to the other 53 sites, at the foot of the dashboard Home tab. */
export default function PortalPromo() {
  return (
    <section aria-label="More from the 53 network" className="grid gap-3 lg:grid-cols-2">
      {PORTALS.map((p) => (
        <a
          key={p.name}
          href={p.href}
          target="_blank"
          rel="noopener noreferrer"
          className="group flex items-center gap-3 rounded-xl border border-slate-200 bg-white px-4 py-3 shadow-sm transition hover:border-slate-300 hover:shadow-md"
        >
          <span
            className="grid h-9 w-9 shrink-0 place-items-center rounded-lg"
            style={{ backgroundColor: `${p.color}1a`, color: p.color }}
          >
            <p.icon className="h-4 w-4" />
          </span>
          <span className="min-w-0 flex-1">
            <span className="block text-sm font-bold text-slate-900">{p.name}</span>
            <span className="block truncate text-xs text-slate-500">{p.body}</span>
          </span>
          <span className="inline-flex shrink-0 items-center gap-1 text-sm font-bold" style={{ color: p.color }}>
            {p.cta} <ExternalLink className="h-3.5 w-3.5" />
          </span>
        </a>
      ))}
    </section>
  );
}
