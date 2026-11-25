import { Button } from "@/shared/components/Button";

/**
 * Shown when a save was refused because someone else changed the record
 * since this form loaded it. Reloading replaces the form with what is stored.
 */
export function StaleNotice({ message, onReload }: { message: string; onReload: () => void }) {
  return (
    <div role="alert" className="mb-4 flex flex-wrap items-center gap-3 rounded-lg border border-warning-500/40 bg-warning-50 px-4 py-3 text-[13.5px] text-warning-600">
      <span className="flex-1">{message}</span>
      <Button variant="secondary" onClick={onReload}>Reload their version</Button>
    </div>
  );
}
