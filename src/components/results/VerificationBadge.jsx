import { ShieldCheck, BadgeCheck, CheckCircle2 } from 'lucide-react';
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/components/ui/tooltip';

/**
 * The result badge, exactly as the server decided it (ResultVerification on
 * the server is the only place the level is worked out). An unknown or
 * missing level shows nothing: no badge without records.
 */
export const VERIFICATION_BADGES = {
  independently_audited: {
    label: 'Independently Audited',
    icon: ShieldCheck,
    tip: 'Official competition results checked and signed off by an independent auditor after approval.',
    className: 'text-emerald-400',
  },
  verified: {
    label: 'Verified',
    icon: BadgeCheck,
    tip: 'Official competition results reviewed and approved by two authorised 53 Challenges administrators.',
    className: 'text-emerald-400',
  },
  approved: {
    label: 'Approved',
    icon: CheckCircle2,
    tip: 'Official competition results approved by an authorised 53 Challenges administrator.',
    className: 'text-sky-400',
  },
};

export function verificationBadge(verification) {
  return VERIFICATION_BADGES[verification?.level] || null;
}

export default function VerificationBadge({ verification, className = '' }) {
  const badge = verificationBadge(verification);
  if (!badge) return null;
  const Icon = badge.icon;
  return (
    <TooltipProvider delayDuration={150}>
      <Tooltip>
        <TooltipTrigger asChild>
          <span
            className={`flex items-center gap-1.5 ${badge.className} ${className}`}
            data-verification={verification.level}
          >
            <Icon className="h-3.5 w-3.5" aria-hidden="true" />
            {badge.label}
            <span className="sr-only">: {badge.tip}</span>
          </span>
        </TooltipTrigger>
        <TooltipContent className="max-w-xs text-center">{badge.tip}</TooltipContent>
      </Tooltip>
    </TooltipProvider>
  );
}
