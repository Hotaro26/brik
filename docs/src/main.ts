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

  // Palette color switcher
  paletteSelect?.addEventListener('change', () => {
    if (!themeEl) return;
    const color = paletteSelect.value;
    themeEl.setAttribute('color', color);
    localStorage.setItem('brik-docs-palette-color', color);
  });

  const savedColor = localStorage.getItem('brik-docs-palette-color');
  if (savedColor && themeEl) {
    themeEl.setAttribute('color', savedColor);
    if (paletteSelect) paletteSelect.value = savedColor;
  }

  // Copy to clipboard buttons
  document.querySelectorAll<HTMLButtonElement>('.copy-btn').forEach(btn => {
    btn.addEventListener('click', async () => {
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
    });
  });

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
