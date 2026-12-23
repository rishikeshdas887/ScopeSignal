import { useEffect, useState } from 'react';
import PapercutCanyon from './components/PapercutCanyon';
import TopBar from './components/TopBar';
import AnalysisPage from './pages/AnalysisPage';
import ClientAccessPage from './pages/ClientAccessPage';
import ClientPortalPage from './pages/ClientPortalPage';
import InsightsPage from './pages/InsightsPage';
import RoleGate, { type UserRole } from './pages/RoleGate';
import WorkspacePage from './pages/WorkspacePage';

function decodeSegment(value: string): string {
  try {
    return decodeURIComponent(value);
  } catch {
    // A malformed % escape must not crash the whole app.
    return value;
  }
}

function initialRole(): UserRole | null {
  const path = window.location.pathname;
  if (path === '/') {
    return null;
  }
  return path.startsWith('/client') ? 'client' : 'freelancer';
}

/** Routes a client may use: the invitation entry, the portal and the public reviews page. */
function isClientRoute(to: string): boolean {
  return to === '/' || to === '/client' || to.startsWith('/client/') || to === '/insights';
}

export default function App() {
  const [path, setPath] = useState(() => window.location.pathname);
  const [role, setRole] = useState<UserRole | null>(initialRole);

  const blockedForClient = role === 'client' && !isClientRoute(path);

  useEffect(() => {
    const onPop = () => setPath(window.location.pathname);
    window.addEventListener('popstate', onPop);
    return () => window.removeEventListener('popstate', onPop);
  }, []);

  useEffect(() => {
    window.scrollTo(0, 0);
  }, [path, role]);

  useEffect(() => {
    if (blockedForClient) {
      // A client cannot open freelancer addresses. Keep the URL and the view in step.
      window.history.replaceState({}, '', '/client');
      setPath('/client');
    }
  }, [blockedForClient]);

  function navigate(to: string) {
    const target = role === 'client' && !isClientRoute(to) ? '/client' : to;
    window.history.pushState({}, '', target);
    setPath(target);
    if (role === null && target.startsWith('/client')) {
      setRole('client');
    }
  }

  function chooseRole(next: UserRole) {
    setRole(next);
    const to = next === 'client' ? '/client' : '/';
    window.history.pushState({}, '', to);
    setPath(to);
  }

  function backToStart() {
    setRole(null);
    window.history.pushState({}, '', '/');
    setPath('/');
  }

  const analysisMatch = path.match(/^\/analysis\/([^/]+)$/);
  const clientMatch = path.match(/^\/client\/([^/]+)$/);

  let content;
  let viewKey = path;
  let gate = false;

  if (blockedForClient) {
    content = <ClientAccessPage navigate={navigate} onBack={backToStart} />;
    viewKey = 'client-access';
  } else if (analysisMatch) {
    content = <AnalysisPage sessionId={decodeSegment(analysisMatch[1])} navigate={navigate} />;
    viewKey = `analysis:${analysisMatch[1]}`;
  } else if (clientMatch) {
    content = <ClientPortalPage token={decodeSegment(clientMatch[1])} navigate={navigate} />;
    viewKey = `portal:${clientMatch[1]}`;
  } else if (path === '/client') {
    content = <ClientAccessPage navigate={navigate} onBack={backToStart} />;
    viewKey = 'client-access';
  } else if (path === '/insights') {
    content = <InsightsPage />;
    viewKey = 'insights';
  } else if (path === '/') {
    if (role === null) {
      content = <RoleGate onChoose={chooseRole} onOpenReviews={() => navigate('/insights')} />;
      viewKey = 'role-gate';
      gate = true;
    } else if (role === 'client') {
      content = <ClientAccessPage navigate={navigate} onBack={backToStart} />;
      viewKey = 'client-access';
    } else {
      content = <WorkspacePage navigate={navigate} />;
      viewKey = 'workspace';
    }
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
    viewKey = 'not-found';
  }

  const clientArea =
    blockedForClient || path.startsWith('/client') || (path === '/' && role === 'client');

  return (
    <>
      <PapercutCanyon />
      <div className="shell">
        {!gate && <TopBar onNavigate={navigate} minimal={clientArea} />}
        <div key={viewKey} className="view-stage">
          {content}
        </div>
      </div>
    </>
  );
}
