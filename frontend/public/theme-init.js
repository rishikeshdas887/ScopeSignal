/*
 * Applies the saved theme before the first paint, so a dark-mode reload never
 * flashes the light background. Keep the storage key in sync with
 * src/theme/themeStore.ts.
 */
(function () {
  try {
    var stored = null;
    try {
      stored = window.localStorage.getItem('scopesignal-theme');
    } catch (error) {
      stored = null;
    }
    var prefersDark =
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-color-scheme: dark)').matches;
    var theme = stored === 'light' || stored === 'dark' ? stored : prefersDark ? 'dark' : 'light';
    document.documentElement.dataset.theme = theme;
    document.documentElement.style.colorScheme = theme;
  } catch (error) {
    document.documentElement.dataset.theme = 'light';
  }
})();
