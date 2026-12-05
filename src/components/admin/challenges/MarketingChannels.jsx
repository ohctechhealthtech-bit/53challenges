import { Megaphone } from 'lucide-react';

/**
 * Where this challenge is promoted: one tick box per active social media
 * account from Admin > Masters & packages > Social media. Optional — it never
 * affects readiness. A new challenge starts with every account ticked.
 *
 * channels: the active accounts ({ id, name, platform, handle }), or null
 * while loading. value: ticked account ids.
 */
export default function MarketingChannels({ channels, value, onChange, disabled }) {
  const ticked = value || [];
  const toggle = (id, on) => onChange(on ? [...new Set([...ticked, id])] : ticked.filter((x) => x !== id));
  return (
    <section className="space-y-3 rounded-xl border border-border bg-card p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 font-heading text-base font-bold"><Megaphone className="h-4 w-4 text-primary" /> Post this challenge on</h3>
        {channels?.length > 0 && !disabled && (
          <span className="flex gap-3 text-xs font-semibold">
            <button type="button" className="text-primary hover:underline" onClick={() => onChange(channels.map((c) => c.id))}>Tick all</button>
            <button type="button" className="text-muted-foreground hover:underline" onClick={() => onChange([])}>None</button>
          </span>
        )}
      </div>
      {channels === null && <p className="text-sm text-muted-foreground">Loading accounts…</p>}
      {channels?.length === 0 && (
        <p className="text-sm text-muted-foreground">
          No social media accounts yet. Add them in Admin → Masters &amp; packages → Social media.
        </p>
      )}
      {channels?.length > 0 && (
        <div className="grid gap-2 sm:grid-cols-2">
          {channels.map((c) => (
            <label key={c.id} className="flex cursor-pointer items-center gap-2.5 rounded-lg border border-border px-3 py-2 text-sm hover:border-primary/50">
              <input type="checkbox" className="h-4 w-4" disabled={disabled} checked={ticked.includes(c.id)}
                onChange={(e) => toggle(c.id, e.target.checked)} />
              <span className="min-w-0">
                <span className="block truncate font-medium">{c.name}</span>
                <span className="block truncate text-xs capitalize text-muted-foreground">{c.platform}{c.handle ? ` · ${c.handle}` : ''}</span>
              </span>
            </label>
          ))}
        </div>
      )}
      <p className="text-xs text-muted-foreground">Optional — it doesn't affect readiness.</p>
    </section>
  );
}
