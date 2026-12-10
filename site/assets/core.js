import { RELEASE_URL } from './release.js';

document.documentElement.classList.add('js');
const still = matchMedia('(prefers-reduced-motion: reduce)').matches;

// Header: glass once the page moves; the sliding rectangle sits under the section on screen.
const nav = document.querySelector('.nav');
const links = [...document.querySelectorAll('.nav__links a[href^="#"]')];
const pill = document.querySelector('.nav__pill');
let ticking = false;
// every section with an id counts, so the rectangle leaves the menu over sections the menu does not name
const sections = [...document.querySelectorAll('main section[id]')];
const place = (a) => {
  if (!pill) return;
  if (!a) { pill.style.opacity = '0'; return; }
  pill.style.width = `${a.offsetWidth}px`;
  pill.style.transform = `translateX(${a.offsetLeft - 5}px)`;
  pill.style.opacity = '1';
};
const onScroll = () => {
  ticking = false;
  nav?.classList.toggle('is-scrolled', scrollY > 24);
  let current = null;
  for (const s of sections) if (s.getBoundingClientRect().top < innerHeight * 0.45) current = s;
  for (const a of links) {
    if (current && a.getAttribute('href') === `#${current.id}`) a.setAttribute('aria-current', 'true');
    else a.removeAttribute('aria-current');
  }
  place(links.find((a) => a.hasAttribute('aria-current')));
};
addEventListener('scroll', () => { if (!ticking) { ticking = true; requestAnimationFrame(onScroll); } }, { passive: true });
addEventListener('resize', onScroll);
onScroll();

// Blocks rise once as they come on screen.
const rising = document.querySelectorAll('.rise');
if (still || !('IntersectionObserver' in window)) rising.forEach((el) => el.classList.add('is-in'));
else {
  const io = new IntersectionObserver((entries) => {
    for (const e of entries) if (e.isIntersecting) { e.target.classList.add('is-in'); io.unobserve(e.target); }
  }, { rootMargin: '0px 0px -8% 0px', threshold: 0.08 });
  rising.forEach((el) => io.observe(el));
}

// The installer (assets/release.js). A download button is written disabled («Скоро» / "Soon"); once the release
// address is filled in it becomes a link to that file with its own label (data-ready).
if (RELEASE_URL) {
  for (const el of document.querySelectorAll('[data-release]')) {
    const a = document.createElement('a');
    a.className = el.className;
    a.href = RELEASE_URL;
    a.innerHTML = el.innerHTML;
    const label = a.querySelector('[data-label]');
    if (label) label.textContent = el.dataset.ready;
    else a.textContent = el.dataset.ready || el.textContent;
    el.replaceWith(a);
  }
  for (const el of document.querySelectorAll('[data-release-note]')) el.hidden = true;
}
