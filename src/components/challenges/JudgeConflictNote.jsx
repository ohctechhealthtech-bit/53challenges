import { Link } from 'react-router-dom';
import { Gavel, ArrowRight } from 'lucide-react';

export const JUDGE_CONFLICT_TEXT = "You're judging this challenge";

/**
 * Shown on a challenge's pages to one of its judges, in place of Enter and
 * Vote: a judge helps decide the winners, so the server refuses their entry
 * and their votes here.
 */
export default function JudgeConflictNote({ className = '' }) {
  return (
    <div className={'mx-auto flex max-w-xl flex-wrap items-center justify-center gap-x-4 gap-y-2 rounded-xl border border-blue-200 bg-blue-50 px-4 py-3 text-sm text-blue-900 ' + className}>
      <span className="inline-flex items-center gap-2 text-left">
        <Gavel className="h-4 w-4 shrink-0 text-blue-600" aria-hidden="true" />
        <span><strong>{JUDGE_CONFLICT_TEXT}.</strong> Judges can&apos;t enter or vote in a challenge they judge.</span>
      </span>
      <Link to="/judge-portal" className="inline-flex items-center gap-1 font-bold text-blue-700 hover:underline">
        Open judge portal <ArrowRight className="h-4 w-4" />
      </Link>
    </div>
  );
}
