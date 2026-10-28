import type { ComponentPropsWithRef } from "react";
import clsx from "clsx";

// ComponentPropsWithRef rather than HTMLAttributes so callers can hold a ref to
// the card — React 19 passes ref to a function component as an ordinary prop,
// which this already spreads onto the div, but the old type did not admit it.
export function Card({ className, ...rest }: ComponentPropsWithRef<"div">) {
  return (
    <div
      className={clsx("rounded-2xl border border-border-subtle bg-surface-raised shadow-card", className)}
      {...rest}
    />
  );
}
