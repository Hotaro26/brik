import './styles.css';
import '@m3e/web/theme';
import '@m3e/web/app-bar';
import '@m3e/web/card';
import '@m3e/web/button';
import '@m3e/web/icon-button';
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
  
  // Search elements
  const searchWrapper = document.getElementById('search-wrapper');
  const searchInput = document.getElementById('doc-search') as HTMLInputElement | null;
  const searchToggleBtn = document.getElementById('search-toggle-btn');
  const searchToggleIcon = document.getElementById('search-toggle-icon');

  // View containers and navigation
  const homeView = document.getElementById('home-view');
  const docsView = document.getElementById('docs-view');
  const navBrandBtn = document.getElementById('nav-brand-btn');
  const sidebarHomeLink = document.getElementById('sidebar-home-link');
  const mobileHomeChip = document.getElementById('mobile-home-chip');
  const homeGetStartedBtn = document.getElementById('home-get-started-btn');
  const homeDownloadBtn = document.getElementById('home-download-btn');

  // ========================================================
  // VIEW SWITCHER (HOME vs DOCS)
  // ========================================================
  function showView(view: 'home' | 'docs', targetSectionId?: string) {
    if (view === 'docs') {
      homeView?.classList.add('hidden');
      docsView?.classList.add('active');

      if (targetSectionId) {
        setTimeout(() => {
          const el = document.getElementById(targetSectionId);
          if (el) {
            el.scrollIntoView({ behavior: 'smooth' });
          }
        }, 80);
      } else {
        window.scrollTo({ top: 0, behavior: 'smooth' });
      }
    } else {
      homeView?.classList.remove('hidden');
      docsView?.classList.remove('active');
      window.scrollTo({ top: 0, behavior: 'smooth' });
    }
  }

  navBrandBtn?.addEventListener('click', () => {
    history.pushState(null, '', '#home');
    showView('home');
  });

  sidebarHomeLink?.addEventListener('click', (e) => {
    e.preventDefault();
    history.pushState(null, '', '#home');
    showView('home');
  });

  mobileHomeChip?.addEventListener('click', (e) => {
    e.preventDefault();
    history.pushState(null, '', '#home');
    showView('home');
  });

  homeGetStartedBtn?.addEventListener('click', () => {
    history.pushState(null, '', '#docs');
    showView('docs', 'overview');
  });

  homeDownloadBtn?.addEventListener('click', () => {
    history.pushState(null, '', '#downloads');
    showView('docs', 'downloads');
  });

  // Feature card links on homepage
  document.querySelectorAll<HTMLAnchorElement>('.home-card-link').forEach(link => {
    link.addEventListener('click', (e) => {
      e.preventDefault();
      const href = link.getAttribute('href');
      if (href && href.startsWith('#')) {
        const targetId = href.substring(1);
        history.pushState(null, '', href);
        showView('docs', targetId);
      }
    });
  });

  // Handle URL hash changes
  function handleHashRoute() {
    const hash = window.location.hash.toLowerCase();
    if (!hash || hash === '#home' || hash === '#/') {
      showView('home');
    } else {
      const sectionId = hash.replace(/^#\/?/, '').replace(/^docs\/?/, '');
      showView('docs', sectionId || undefined);
    }
  }

  window.addEventListener('hashchange', handleHashRoute);
  handleHashRoute();

  // ========================================================
  // 3D PHONE MOCKUP AUTO-CHANGING SCREENSHOTS
  // ========================================================
  const slides = document.querySelectorAll<HTMLImageElement>('.screenshot-slide');
  const dotsContainer = document.getElementById('carousel-dots');
  let currentSlide = 0;
  let slideInterval: number | undefined;

  // Build carousel indicator dots
  if (dotsContainer && slides.length > 0) {
    dotsContainer.innerHTML = '';
    slides.forEach((_, idx) => {
      const dot = document.createElement('div');
      dot.className = `screenshot-dot ${idx === 0 ? 'active' : ''}`;
      dot.title = `Screenshot ${idx + 1}`;
      dot.addEventListener('click', () => {
        goToSlide(idx);
        restartSlideTimer();
      });
      dotsContainer.appendChild(dot);
    });
  }

  function goToSlide(index: number) {
    if (slides.length === 0) return;
    slides[currentSlide].classList.remove('active');
    currentSlide = (index + slides.length) % slides.length;
    slides[currentSlide].classList.add('active');

    const dots = dotsContainer?.querySelectorAll('.screenshot-dot');
    dots?.forEach((d, i) => {
      if (i === currentSlide) d.classList.add('active');
      else d.classList.remove('active');
    });
  }

  function nextSlide() {
    goToSlide(currentSlide + 1);
  }

  function startSlideTimer() {
    slideInterval = window.setInterval(nextSlide, 3400);
  }

  function restartSlideTimer() {
    if (slideInterval) clearInterval(slideInterval);
    startSlideTimer();
  }

  startSlideTimer();

  // Tactile 3D Tilt Hover interaction on phone mockup (desktops only)
  const mockupWrapper = document.querySelector<HTMLElement>('.home-mockup-wrapper');
  const phoneDevice = document.getElementById('phone-mockup');

  mockupWrapper?.addEventListener('mousemove', (e) => {
    if (!phoneDevice || window.innerWidth <= 768 || !window.matchMedia('(hover: hover)').matches) return;
    const rect = mockupWrapper.getBoundingClientRect();
    const x = e.clientX - rect.left - rect.width / 2;
    const y = e.clientY - rect.top - rect.height / 2;
    const rotateY = (x / (rect.width / 2)) * 14 - 10;
    const rotateX = -(y / (rect.height / 2)) * 10 + 4;
    phoneDevice.style.transform = `rotateY(${rotateY}deg) rotateX(${rotateX}deg) scale(1.02)`;
  });

  mockupWrapper?.addEventListener('mouseleave', () => {
    if (!phoneDevice) return;
    phoneDevice.style.transform = '';
  });

  // ========================================================
  // THEME MODES & MONET PALETTE COLOR PICKER
  // ========================================================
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

  const savedMode = localStorage.getItem('brik-docs-theme-mode') as 'dark' | 'light' | 'amoled' | null;
  if (savedMode) {
    applyThemeMode(savedMode);
  }

  themeToggleBtn?.addEventListener('click', () => {
    if (currentMode === 'dark') applyThemeMode('amoled');
    else if (currentMode === 'amoled') applyThemeMode('light');
    else applyThemeMode('dark');
  });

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

  // ========================================================
  // CLIPBOARD COPY BUTTONS
  // ========================================================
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

  // ========================================================
  // DYNAMIC GITHUB RELEASES AUTO-FETCHING
  // ========================================================
  function applyReleaseData(release: GitHubRelease) {
    const tagName = release.tag_name || 'v2.2.6';
    const formattedDate = new Date(release.published_at).toLocaleDateString(undefined, {
      year: 'numeric',
      month: 'short',
      day: 'numeric'
    });

    // Update ALL dynamic version placeholders across the website
    document.querySelectorAll('.dynamic-latest-version').forEach(el => {
      el.textContent = tagName;
    });

    const headerVer = document.getElementById('header-version');
    if (headerVer) headerVer.textContent = tagName;

    const heroLabel = document.getElementById('hero-download-label');
    if (heroLabel) heroLabel.textContent = `Download APK (${tagName})`;

    const dlTag = document.getElementById('download-release-tag');
    if (dlTag) dlTag.textContent = tagName;

    const dlDate = document.getElementById('download-release-date');
    if (dlDate) dlDate.textContent = `Released ${formattedDate}`;

    const fossHashMatch = release.body ? release.body.match(/FOSS APK[^\n]*\n\s*([a-f0-9]{64})/i) : null;
    const fullHashMatch = release.body ? release.body.match(/Full APK[^\n]*\n\s*([a-f0-9]{64})/i) : null;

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
  }

  async function fetchLatestGitHubRelease() {
    // 1. Apply cached release data immediately to prevent network latency flash
    try {
      const cached = localStorage.getItem('brik-cached-latest-release');
      if (cached) {
        const release: GitHubRelease = JSON.parse(cached);
        applyReleaseData(release);
      }
    } catch {
      // ignore
    }

    // 2. Fetch fresh release metadata from GitHub
    try {
      const res = await fetch('https://api.github.com/repos/Hotaro26/brik/releases/latest');
      if (!res.ok) return;

      const release: GitHubRelease = await res.json();
      localStorage.setItem('brik-cached-latest-release', JSON.stringify(release));
      applyReleaseData(release);
    } catch (e) {
      console.warn('Could not auto-fetch latest release from GitHub, keeping bundled values', e);
    }
  }

  fetchLatestGitHubRelease();

  // ========================================================
  // COLLAPSIBLE SEARCH BAR TOGGLE & BEHAVIOR
  // ========================================================
  searchToggleBtn?.addEventListener('click', () => {
    if (!searchWrapper) return;
    const isExpanded = searchWrapper.classList.contains('expanded');

    if (isExpanded) {
      if (searchInput && searchInput.value) {
        searchInput.value = '';
        searchInput.dispatchEvent(new Event('input'));
      }
      searchWrapper.classList.remove('expanded');
      if (searchToggleIcon) searchToggleIcon.textContent = 'search';
    } else {
      searchWrapper.classList.add('expanded');
      if (searchToggleIcon) searchToggleIcon.textContent = 'close';
      setTimeout(() => searchInput?.focus(), 50);
    }
  });

  searchInput?.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') {
      searchWrapper?.classList.remove('expanded');
      if (searchToggleIcon) searchToggleIcon.textContent = 'search';
      if (searchInput.value) {
        searchInput.value = '';
        searchInput.dispatchEvent(new Event('input'));
      }
    }
  });

  document.addEventListener('click', (e) => {
    if (searchWrapper && searchWrapper.classList.contains('expanded')) {
      if (!searchWrapper.contains(e.target as Node)) {
        if (!searchInput?.value.trim()) {
          searchWrapper.classList.remove('expanded');
          if (searchToggleIcon) searchToggleIcon.textContent = 'search';
        }
      }
    }
  });

  // In-page search (switches to docs view if searching)
  searchInput?.addEventListener('input', () => {
    const query = searchInput.value.toLowerCase().trim();
    if (!query) {
      document.querySelectorAll('section.doc-section, .hero-banner').forEach(el => {
        (el as HTMLElement).style.display = '';
      });
      return;
    }

    showView('docs');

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

  // Active Section Spy for Sidebar, Table of Contents, and Mobile Quick-Jump Nav
  const sections = document.querySelectorAll<HTMLElement>('section.doc-section, section.hero-banner');
  const navLinks = document.querySelectorAll<HTMLAnchorElement>('.sidebar-link');
  const tocLinks = document.querySelectorAll<HTMLAnchorElement>('.toc-link');
  const mobileNavChips = document.querySelectorAll<HTMLAnchorElement>('.mobile-nav-chip');

  // Handle smooth scroll clicks on mobile nav chips
  mobileNavChips.forEach(chip => {
    chip.addEventListener('click', (e) => {
      e.preventDefault();
      const href = chip.getAttribute('href');
      if (href && href.startsWith('#')) {
        const targetId = href.substring(1);
        history.pushState(null, '', href);
        showView('docs', targetId);
      }
    });
  });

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

        mobileNavChips.forEach(chip => {
          if (chip.getAttribute('href') === `#${id}`) {
            chip.classList.add('active');
            chip.scrollIntoView({ inline: 'center', block: 'nearest', behavior: 'smooth' });
          } else {
            chip.classList.remove('active');
          }
        });
      }
    });
  }, {
    rootMargin: '-20% 0px -70% 0px'
  });

  sections.forEach(sec => observer.observe(sec));
});
