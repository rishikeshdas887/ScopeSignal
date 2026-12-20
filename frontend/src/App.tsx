import { useEffect, useState } from 'react';
import TopBar from './components/TopBar';
import AnalysisPage from './pages/AnalysisPage';
import WorkspacePage from './pages/WorkspacePage';

function decodeSegment(value: string): string {
  try {
    return decodeURIComponent(value);
  } catch {
    // A malformed % escape must not crash the whole app.
    return value;
  }
}

export default function App() {
  const [path, setPath] = useState(() => window.location.pathname);

  useEffect(() => {
    const onPop = () => setPath(window.location.pathname);
    window.addEventListener('popstate', onPop);
    return () => window.removeEventListener('popstate', onPop);
  }, []);

  useEffect(() => {
    window.scrollTo(0, 0);
  }, [path]);

  function navigate(to: string) {
    window.history.pushState({}, '', to);
    setPath(to);
  }

  const analysisMatch = path.match(/^\/analysis\/([^/]+)$/);

  let content;
  if (analysisMatch) {
    content = <AnalysisPage sessionId={decodeSegment(analysisMatch[1])} navigate={navigate} />;
  } else if (path === '/') {
    content = <WorkspacePage navigate={navigate} />;
  } else {
    content = (
      <main className="page">
        <h1>Page not found</h1>
        <p className="lede">That address does not exist in ScopeSignal.</p>
        <button type="button" className="btn btn-primary" onClick={() => navigate('/')}>
          Back to workspace
        </button>
      </main>
    );
  }

  return (
    <div className="shell">
      <TopBar onHome={() => navigate('/')} />
      {content}
    </div>
  );
}
