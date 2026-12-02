/**
 * Viral challenge entry: checks the chosen video before upload (the server
 * checks the uploaded file again) and collects the consents the server
 * requires.
 */
export const VIRAL_MAX_BYTES = 200 * 1024 * 1024;
const TYPES = ['video/mp4', 'video/quicktime', 'video/x-m4v', 'video/3gpp', 'video/webm'];

/** Resolves to an error message, or '' when the file is fine. */
export function checkVideoFile(file, maxSeconds = 53) {
  if (!file) return Promise.resolve('Please add your video.');
  const type = (file.type || '').toLowerCase();
  if (type && !TYPES.includes(type)) return Promise.resolve('Please choose an MP4, MOV or WebM video.');
  if (file.size > VIRAL_MAX_BYTES) return Promise.resolve('That video is over 200 MB. Trim it or record at a lower quality.');
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file);
    const v = document.createElement('video');
    v.preload = 'metadata';
    const done = (msg) => { URL.revokeObjectURL(url); resolve(msg); };
    v.onloadedmetadata = () => {
      const d = v.duration;
      if (Number.isFinite(d) && d > maxSeconds + 0.5) {
        done(`Your video is ${Math.round(d)} seconds long. The limit is ${maxSeconds} seconds: trim it and add it again.`);
      } else {
        done('');
      }
    };
    // Some formats can't be read here; the server measures the uploaded file.
    v.onerror = () => done('');
    setTimeout(() => done(''), 8000);
    v.src = url;
  });
}

export const EMPTY_CONSENT = { rules_accepted: false, participants_consent: false, public_display_consent: false, guardian_confirmed: false };

export function consentComplete(consent, involvesChildren) {
  return consent.rules_accepted && consent.participants_consent && consent.public_display_consent
    && (!involvesChildren || consent.guardian_confirmed);
}

export default function ViralEntryConsent({ value, onChange, involvesChildren, title, error }) {
  const set = (k) => (e) => onChange({ ...value, [k]: e.target.checked });
  const box = 'mt-0.5 h-4 w-4 shrink-0 accent-[hsl(var(--primary))]';
  return (
    <fieldset className="space-y-3 rounded-xl border border-border bg-secondary p-4 text-sm">
      <legend className="px-1 font-semibold">Before you submit to {title}</legend>
      <label className="flex gap-3"><input type="checkbox" className={box} checked={value.rules_accepted} onChange={set('rules_accepted')} /> I've read and follow the challenge rules (no dangerous activities, pranks that frighten anyone, or distress).</label>
      <label className="flex gap-3"><input type="checkbox" className={box} checked={value.participants_consent} onChange={set('participants_consent')} /> Everyone who can be identified in my video agreed to take part and to be filmed.</label>
      <label className="flex gap-3"><input type="checkbox" className={box} checked={value.public_display_consent} onChange={set('public_display_consent')} /> Everyone in it agreed to the video being shown publicly on 53 Challenges once approved.</label>
      {involvesChildren && (
        <label className="flex gap-3 rounded-lg border border-amber-400/50 bg-amber-400/10 p-3">
          <input type="checkbox" className={box} checked={value.guardian_confirmed} onChange={set('guardian_confirmed')} />
          I am the parent or legal guardian of every child in this video, I give permission for it to be recorded, uploaded and shown publicly, and the child was safe and happy throughout.
        </label>
      )}
      <p className="text-xs text-muted-foreground">A person reviews every entry before it appears. Location data in your video is not shown, and you can ask us to remove your entry at any time.</p>
      {error && <p className="text-sm text-destructive" role="alert">{error}</p>}
    </fieldset>
  );
}
