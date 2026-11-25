import { NavLink, Outlet } from "react-router-dom";
import clsx from "clsx";
import { ListOrdered, TicketPlus, type LucideIcon } from "lucide-react";

interface ReceptionTab {
  to: string;
  label: string;
  icon: LucideIcon;
}

// Reception management: today's queue, and the desk where reception issues a
// token by hand (registered patients and walk-ins). Same tab strip as the
// pharmacy module.
const TABS: ReceptionTab[] = [
  { to: "/app/reception/manual-token", label: "Manual token", icon: TicketPlus },
  { to: "/app/reception/queue", label: "Queue management", icon: ListOrdered },
];

export function ReceptionLayout() {
  return (
    <div>
      <nav aria-label="Reception management" className="mb-6 flex items-end border-b border-border-subtle">
        <div className="flex min-w-0 flex-1 overflow-x-auto [scrollbar-width:none] [&::-webkit-scrollbar]:hidden">
          {TABS.map(({ to, label, icon: Icon }) => (
            <NavLink
              key={to}
              to={to}
              className={({ isActive }) =>
                clsx(
                  "flex min-h-11 shrink-0 items-center gap-2 whitespace-nowrap border-b-2 px-3.5 text-[13.5px] font-medium transition-colors duration-150",
                  "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-brand-400",
                  isActive
                    ? "border-brand-500 text-text-accent"
                    : "border-transparent text-text-secondary hover:text-text-primary",
                )
              }
            >
              <Icon className="size-4" aria-hidden />
              {label}
            </NavLink>
          ))}
        </div>
      </nav>
      <Outlet />
    </div>
  );
}
