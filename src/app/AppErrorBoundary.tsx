import { Component, type ErrorInfo, type ReactNode } from "react";

interface Props {
  children: ReactNode;
}

interface State {
  error: Error | null;
}

// Keep a rendering error from turning the whole app into a blank page. The
// detailed error remains in the browser console for local debugging.
export class AppErrorBoundary extends Component<Props, State> {
  state: State = { error: null };

  static getDerivedStateFromError(error: Error): State {
    return { error };
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error("App render failed", error, info.componentStack);
  }

  render() {
    const error = this.state.error;
    if (error) {
      return (
        <main className="grid min-h-screen place-items-center bg-surface-sunken px-4 py-10">
          <section className="w-full max-w-lg rounded-2xl border border-border-subtle bg-surface-raised p-6 shadow-sm">
            <h1 className="text-lg font-semibold text-text-primary">This page couldn’t load</h1>
            <p className="mt-2 text-sm text-text-secondary">
              Reload the page to try again. If this keeps happening, check the browser console for the render error.
            </p>
            {import.meta.env.DEV && (
              <pre className="mt-4 max-h-48 overflow-auto whitespace-pre-wrap rounded-lg bg-surface-sunken p-3 text-xs text-critical-600">
                {error.name}: {error.message}
              </pre>
            )}
            <button
              type="button"
              onClick={() => window.location.reload()}
              className="mt-5 rounded-lg bg-brand-500 px-4 py-2 text-sm font-semibold text-white hover:bg-brand-600 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
            >
              Reload page
            </button>
          </section>
        </main>
      );
    }
    return this.props.children;
  }
}
