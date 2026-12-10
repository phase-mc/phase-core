import { RELEASE_URL } from './release.js';

// The mark's phase grows once on load, from the new moon to the page's phase (docs/design-system.md, Знак).
// Only the lit side's path changes; under reduced motion it stands at its phase.
const R = 11.5, C = 13;
const path = (f) => {
  const rx = R * Math.abs(1 - 2 * f), s = f > 0.5 ? 1 : 0;
  return `M${C} ${C - R}A${R} ${R} 0 0 1 ${C} ${C + R}A${rx.toFixed(3)} ${R} 0 0 ${s} ${C} ${C - R}Z`;
};
const lit = [...document.querySelectorAll('.moon__lit[data-grow]')];
if (lit.length && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
  const to = 0.6, dur = 900, t0 = performance.now();
  const ease = (t) => 1 - Math.pow(1 - t, 3);
  const step = (now) => {
    const t = Math.min(1, (now - t0) / dur), d = path(to * ease(t));
    for (const p of lit) p.setAttribute('d', d);
    if (t < 1) requestAnimationFrame(step);
  };
  for (const p of lit) p.setAttribute('d', path(0));
  requestAnimationFrame(step);
}

// Before and after (#client): one range input over the stage sets --x for every pair, the line follows it by
// transform and the second frame is cut by a clip-path. Without script the line stands in the middle.
for (const stage of document.querySelectorAll('.compare-stage')) {
  const range = stage.querySelector(':scope > .compare__range');
  if (!range) continue;
  const set = () => stage.style.setProperty('--x', range.value);
  range.addEventListener('input', set);
  set();
}

// The installer (assets/release.js). A download button is written as a disabled «Скоро» button; once the
// release address is filled in it becomes a link to that file with its own label (data-ready).
if (RELEASE_URL) {
  for (const el of document.querySelectorAll('[data-release]')) {
    const a = document.createElement('a');
    a.className = el.className;
    a.href = RELEASE_URL;
    a.textContent = el.dataset.ready || el.textContent;
    el.replaceWith(a);
  }
  for (const el of document.querySelectorAll('[data-release-note]')) el.hidden = true;
}
