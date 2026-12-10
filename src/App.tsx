import { AppProviders } from "@/app/providers";
import { AppRouter } from "@/app/router";
import { AppErrorBoundary } from "@/app/AppErrorBoundary";

function App() {
  return (
    <AppErrorBoundary>
      <AppProviders>
        <AppRouter />
      </AppProviders>
    </AppErrorBoundary>
  );
}

export default App;
