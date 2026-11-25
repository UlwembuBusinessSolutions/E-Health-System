import { useEffect } from "react";

/**
 * While `changed`, leaving asks first: closing or reloading the tab (the
 * browser's own prompt) and following any link inside the app, since the
 * router here (BrowserRouter) cannot block navigation itself. Buttons that
 * navigate (Back, Cancel) ask on their own.
 */
export function useUnsavedChangesGuard(changed: boolean, message: string) {
  useEffect(() => {
    if (!changed) return;
    const warn = (event: BeforeUnloadEvent) => event.preventDefault();
    const onLinkClick = (event: MouseEvent) => {
      const link = (event.target as Element | null)?.closest?.("a[href]");
      if (!link || link.getAttribute("target") === "_blank" || event.defaultPrevented) return;
      if (!window.confirm(message)) {
        event.preventDefault();
        event.stopPropagation();
      }
    };
    window.addEventListener("beforeunload", warn);
    document.addEventListener("click", onLinkClick, true);
    return () => {
      window.removeEventListener("beforeunload", warn);
      document.removeEventListener("click", onLinkClick, true);
    };
  }, [changed, message]);
}
