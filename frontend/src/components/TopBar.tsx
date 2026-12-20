interface TopBarProps {
  onHome: () => void;
}

export default function TopBar({ onHome }: TopBarProps) {
  return (
    <header className="topbar">
      <button type="button" className="brand" onClick={onHome} aria-label="ScopeSignal home">
        <span className="wordmark">ScopeSignal</span>
      </button>
      <span className="tagline">From vague requests to clear expectations.</span>
    </header>
  );
}
