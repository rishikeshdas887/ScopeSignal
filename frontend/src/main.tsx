import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App';
import { initTheme } from './theme/themeStore';

initTheme();
import './styles/tokens.css';
import './styles/base.css';
import './styles/theme-toggle.css';
import './styles/dark.css';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
