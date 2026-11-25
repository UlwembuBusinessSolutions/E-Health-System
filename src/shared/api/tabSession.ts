import { getTenantSlug, getTenantToken, adoptTenantSession } from "./auth";

// Opening the app in another tab (a pasted link, Ctrl-click, "Open in new
// tab", a print window) without having to sign in again.
//
// The session lives in sessionStorage, which is per tab: it is gone when the
// tab closes, so a signed-in session never outlives the browser's open tabs
// (auth.ts). A new tab starts with nothing, so it asks the tabs already open
// on this site for the session over a BroadcastChannel (same origin only;
// nothing leaves the browser). If one of them is signed in it answers, and the
// new tab keeps its own copy. With every tab closed, nobody answers and the
// next tab signs in as usual. Signing out in one tab signs out all of them.

const CHANNEL = "ulwembu-session";
const ASK_TIMEOUT_MS = 400;

type Message =
  | { type: "ask"; id: string }
  | { type: "answer"; id: string; token: string; slug: string | null }
  | { type: "signed-out" };

const channel: BroadcastChannel | null = typeof BroadcastChannel === "undefined" ? null : new BroadcastChannel(CHANNEL);

// Answers other tabs' requests while this tab is signed in.
channel?.addEventListener("message", (event: MessageEvent<Message>) => {
  const message = event.data;
  if (message?.type !== "ask") return;
  const token = getTenantToken();
  if (token) channel.postMessage({ type: "answer", id: message.id, token, slug: getTenantSlug() } satisfies Message);
});

// Asks the other open tabs for their session. Resolves true once one has
// answered and its session is stored in this tab; false if none answers.
export function askOpenTabsForSession(): Promise<boolean> {
  if (!channel || getTenantToken()) return Promise.resolve(!!getTenantToken());
  const id = `${Date.now()}-${Math.random().toString(36).slice(2)}`;
  return new Promise((resolve) => {
    const done = (ok: boolean) => {
      channel.removeEventListener("message", onMessage);
      clearTimeout(timer);
      resolve(ok);
    };
    const onMessage = (event: MessageEvent<Message>) => {
      const message = event.data;
      if (message?.type === "answer" && message.id === id && message.token) {
        adoptTenantSession(message.token, message.slug);
        done(true);
      }
    };
    const timer = setTimeout(() => done(false), ASK_TIMEOUT_MS);
    channel.addEventListener("message", onMessage);
    channel.postMessage({ type: "ask", id } satisfies Message);
  });
}

// Tells the other tabs this session was signed out, so they sign out too.
export function announceSignOut(): void {
  channel?.postMessage({ type: "signed-out" } satisfies Message);
}

// Runs when another tab signs out.
export function onSignedOutElsewhere(handler: () => void): () => void {
  if (!channel) return () => {};
  const listener = (event: MessageEvent<Message>) => {
    if (event.data?.type === "signed-out") handler();
  };
  channel.addEventListener("message", listener);
  return () => channel.removeEventListener("message", listener);
}
