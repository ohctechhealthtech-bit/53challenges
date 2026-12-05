// One criterion's score field, shared by every judge scoring box.
// Refuses keystrokes that can't be a score (more than two digits, a second
// decimal, letters, minus) and says what is wrong as soon as it is typed.
import { MAX_PER_CRITERION, acceptScoreInput, scoreFieldError } from '@/lib/judgeRubric';

export default function ScoreInput({ id, label, value, onChange, disabled, className = '', messageClassName = '' }) {
  const text = value ?? '';
  const error = scoreFieldError(text);
  const msgId = id ? `${id}-error` : undefined;

  return (
    <>
      <input
        id={id}
        type="text"
        inputMode="decimal"
        autoComplete="off"
        maxLength={4}
        disabled={disabled}
        value={text}
        onChange={(e) => {
          const next = acceptScoreInput(e.target.value);
          if (next !== null) onChange(next);
        }}
        placeholder="0"
        aria-label={`${label}, 0 to ${MAX_PER_CRITERION}`}
        aria-invalid={error ? 'true' : undefined}
        aria-describedby={error ? msgId : undefined}
        className={`${className} ${error ? '!border-red-500 ring-1 ring-red-500/40' : ''}`}
      />
      {error && (
        <span id={msgId} role="alert" className={`mt-1 block text-[11px] font-semibold text-red-600 ${messageClassName}`}>
          {error}
        </span>
      )}
    </>
  );
}
