import MerciWordmark from './MerciWordmark';

interface TopBarProps {
  onNavigate: (to: string) => void;
  minimal?: boolean;
}

export default function TopBar({ onNavigate, minimal = false }: TopBarProps) {
  return (
    <header className={`topbar ${minimal ? 'topbar-minimal' : ''}`}>
      <button type="button" className="brand" onClick={() => onNavigate('/')} aria-label="ScopeSignal home">
        <span className="brand-mark" aria-hidden="true">
          ◇
        </span>
        <MerciWordmark />
      </button>
      {minimal ? (
        <span className="topbar-context">Client portal</span>
      ) : (
        <>
          <nav className="topnav" aria-label="Main">
            <button type="button" className="nav-link" onClick={() => onNavigate('/')}>
              Workspace
            </button>
            <button type="button" className="nav-link" onClick={() => onNavigate('/insights')}>
              Reviews &amp; insights
            </button>
          </nav>
          <button
            type="button"
            className="btn btn-primary btn-small topbar-cta"
            onClick={() => onNavigate('/')}
          >
            New analysis
          </button>
        </>
      )}
    </header>
  );
}
