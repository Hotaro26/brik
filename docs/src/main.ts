import '@m3e/web/theme';
import '@m3e/web/app-bar';
import '@m3e/web/card';
import '@m3e/web/button';
import '@m3e/web/badge';
import '@m3e/web/callout';
import '@m3e/web/chips';
import '@m3e/web/divider';
import '@m3e/web/expansion-panel';
import type { M3eThemeElement } from '@m3e/web/theme';

interface GitHubReleaseAsset {
  name: string;
  size: number;
  browser_download_url: string;
}

interface GitHubRelease {
  tag_name: string;
  name: string;
  published_at: string;
  body: string;
  assets: GitHubReleaseAsset[];
}

document.addEventListener('DOMContentLoaded', () => {
  const themeEl = document.getElementById('app-theme') as (HTMLElement & M3eThemeElement) | null;
  const themeToggleBtn = document.getElementById('theme-toggle-btn');
  const themeIcon = document.getElementById('theme-icon');
  const paletteSelect = document.getElementById('palette-select') as HTMLSelectElement | null;
  const searchInput = document.getElementById('doc-search') as HTMLInputElement | null;

  // Theme Modes: 'dark', 'light', 'amoled'
  let currentMode: 'dark' | 'light' | 'amoled' = 'dark';

  function applyThemeMode(mode: 'dark' | 'light' | 'amoled') {
    currentMode = mode;
    if (!themeEl) return;

    if (mode === 'light') {
      themeEl.setAttribute('scheme', 'light');
      document.body.style.backgroundColor = '';
      if (themeIcon) themeIcon.textContent = 'light_mode';
    } else if (mode === 'dark') {
      themeEl.setAttribute('scheme', 'dark');
      document.body.style.backgroundColor = '';
      if (themeIcon) themeIcon.textContent = 'dark_mode';
    } else if (mode === 'amoled') {
      themeEl.setAttribute('scheme', 'dark');
      document.body.style.backgroundColor = '#000000';
      if (themeIcon) themeIcon.textContent = 'contrast';
    }
    localStorage.setItem('brik-docs-theme-mode', mode);
  }

  // Restore saved theme mode
  const savedMode = localStorage.getItem('brik-docs-theme-mode') as 'dark' | 'light' | 'amoled' | null;
  if (savedMode) {
    applyThemeMode(savedMode);
  }

  // Toggle theme button
  themeToggleBtn?.addEventListener('click', () => {
    if (currentMode === 'dark') applyThemeMode('amoled');
    else if (currentMode === 'amoled') applyThemeMode('light');
    else applyThemeMode('dark');
  });

  // Palette color switcher supporting Monochrome, Pink, Cherry Red, etc.
  function applyPaletteColor(colorVal: string) {
    if (!themeEl) return;
    if (colorVal === 'monochrome') {
      themeEl.setAttribute('variant', 'monochrome');
      themeEl.setAttribute('color', '#8A8A8E');
    } else {
      themeEl.setAttribute('variant', 'tonal-spot');
      themeEl.setAttribute('color', colorVal);
    }
    localStorage.setItem('brik-docs-palette-color', colorVal);
  }

  paletteSelect?.addEventListener('change', () => {
    if (paletteSelect) applyPaletteColor(paletteSelect.value);
  });

  const savedColor = localStorage.getItem('brik-docs-palette-color');
  if (savedColor) {
    applyPaletteColor(savedColor);
    if (paletteSelect) paletteSelect.value = savedColor;
  }

  // Bind copy to clipboard buttons
  function bindCopyButtons() {
    document.querySelectorAll<HTMLButtonElement>('.copy-btn').forEach(btn => {
      btn.onclick = async () => {
        const text = btn.getAttribute('data-clipboard');
        if (!text) return;

        try {
          await navigator.clipboard.writeText(text);
          const originalHtml = btn.innerHTML;
          btn.innerHTML = `<span class="material-symbols-outlined" style="font-size: 15px; color: #4CAF50;">check</span> Copied!`;
          setTimeout(() => {
            btn.innerHTML = originalHtml;
          }, 2000);
        } catch (err) {
          console.error('Failed to copy', err);
        }
      };
    });
  }
  bindCopyButtons();

  // Dynamic GitHub Release Auto-Fetching
  async function fetchLatestGitHubRelease() {
    try {
      const res = await fetch('https://api.github.com/repos/Hotaro26/brik/releases/latest');
      if (!res.ok) return;

      const release: GitHubRelease = await res.json();
      const tagName = release.tag_name || 'v2.2.6';
      const formattedDate = new Date(release.published_at).toLocaleDateString(undefined, {
        year: 'numeric',
        month: 'short',
        day: 'numeric'
      });

      // Update header & badges
      const headerVer = document.getElementById('header-version');
      if (headerVer) headerVer.textContent = tagName;

      const heroLabel = document.getElementById('hero-download-label');
      if (heroLabel) heroLabel.textContent = `Download APK (${tagName})`;

      const dlTag = document.getElementById('download-release-tag');
      if (dlTag) dlTag.textContent = tagName;

      const dlDate = document.getElementById('download-release-date');
      if (dlDate) dlDate.textContent = `Released ${formattedDate}`;

      // Extract verification hashes from release notes body if available
      const fossHashMatch = release.body.match(/FOSS APK[^\n]*\n\s*([a-f0-9]{64})/i);
      const fullHashMatch = release.body.match(/Full APK[^\n]*\n\s*([a-f0-9]{64})/i);

      // Find Assets
      const fullAsset = release.assets.find(a => a.name.includes('full') && a.name.endsWith('.apk')) ||
                        release.assets.find(a => a.name.endsWith('.apk'));
      const fossAsset = release.assets.find(a => a.name.includes('foss') && a.name.endsWith('.apk'));

      if (fullAsset) {
        const fullSizeMb = (fullAsset.size / (1024 * 1024)).toFixed(1);
        const fullBtn = document.getElementById('download-full-btn');
        if (fullBtn) fullBtn.setAttribute('href', fullAsset.browser_download_url);

        const fullLabel = document.getElementById('download-full-label');
        if (fullLabel) fullLabel.textContent = `Download ${fullAsset.name} (${fullSizeMb} MB)`;

        if (fullHashMatch && fullHashMatch[1]) {
          const hashText = document.getElementById('download-full-hash-text');
          if (hashText) hashText.textContent = `SHA-256: ${fullHashMatch[1]}`;

          const copyBtn = document.getElementById('download-full-copy-btn');
          if (copyBtn) copyBtn.setAttribute('data-clipboard', fullHashMatch[1]);
        }
      }

      if (fossAsset) {
        const fossSizeMb = (fossAsset.size / (1024 * 1024)).toFixed(1);
        const fossBtn = document.getElementById('download-foss-btn');
        if (fossBtn) fossBtn.setAttribute('href', fossAsset.browser_download_url);

        const fossLabel = document.getElementById('download-foss-label');
        if (fossLabel) fossLabel.textContent = `Download ${fossAsset.name} (${fossSizeMb} MB)`;

        if (fossHashMatch && fossHashMatch[1]) {
          const hashText = document.getElementById('download-foss-hash-text');
          if (hashText) hashText.textContent = `SHA-256: ${fossHashMatch[1]}`;

          const copyBtn = document.getElementById('download-foss-copy-btn');
          if (copyBtn) copyBtn.setAttribute('data-clipboard', fossHashMatch[1]);
        }
      }

      bindCopyButtons();
    } catch (e) {
      console.warn('Could not auto-fetch latest release from GitHub, keeping bundled values', e);
    }
  }

  fetchLatestGitHubRelease();

  // Simple in-page search
  searchInput?.addEventListener('input', () => {
    const query = searchInput.value.toLowerCase().trim();
    if (!query) {
      document.querySelectorAll('section.doc-section, .hero-banner').forEach(el => {
        (el as HTMLElement).style.display = '';
      });
      return;
    }

    document.querySelectorAll('section.doc-section').forEach(el => {
      const sec = el as HTMLElement;
      const text = sec.innerText.toLowerCase();
      if (text.includes(query)) {
        sec.style.display = '';
      } else {
        sec.style.display = 'none';
      }
    });
  });

  // Active Section Spy for Sidebar and Table of Contents
  const sections = document.querySelectorAll<HTMLElement>('section.doc-section, section.hero-banner');
  const navLinks = document.querySelectorAll<HTMLAnchorElement>('.sidebar-link');
  const tocLinks = document.querySelectorAll<HTMLAnchorElement>('.toc-link');

  const observer = new IntersectionObserver((entries) => {
    entries.forEach(entry => {
      if (entry.isIntersecting) {
        const id = entry.target.getAttribute('id');
        if (!id) return;

        navLinks.forEach(link => {
          if (link.getAttribute('href') === `#${id}`) {
            link.classList.add('active');
          } else {
            link.classList.remove('active');
          }
        });

        tocLinks.forEach(link => {
          if (link.getAttribute('href') === `#${id}`) {
            link.classList.add('active');
          } else {
            link.classList.remove('active');
          }
        });
      }
    });
  }, {
    rootMargin: '-20% 0px -70% 0px'
  });

  sections.forEach(sec => observer.observe(sec));
});
