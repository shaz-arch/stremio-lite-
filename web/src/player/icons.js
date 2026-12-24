// One outline set, all drawn on the same 24 × 24 grid (as Modern's: Material's outlined shapes, redrawn as strokes).
const P = {
  back: 'M20 12H5M11 5l-7 7 7 7', play: 'M8 5.5v13l10.5-6.5z', pause: 'M9 5.5v13M15 5.5v13', tune: 'M4 7h9M17 7h3M4 17h3M11 17h9M15 4.5v5M9 14.5v5', undo: 'M8 5 4 9l4 4M4.5 9H14a5.5 5.5 0 0 1 0 11h-4',
  full: 'M5 9V5h4M15 5h4v4M19 15v4h-4M9 19H5v-4', small: 'M9 5v4H5M19 9h-4V5M15 19v-4h4M5 15h4v4', sound: 'M4 9.5v5h3.5L12 18.5v-13L7.5 9.5zM15.5 9a4 4 0 0 1 0 6M18 6.5a8 8 0 0 1 0 11', mute: 'M4 9.5v5h3.5L12 18.5v-13L7.5 9.5zM16 9.5l5 5M21 9.5l-5 5', subs: 'M4 5.5h16v13H4zM7.5 14.5h5M15 14.5h1.5M7.5 11h2M12 11h4.5', close: 'M6 6l12 12M18 6 6 18', history: 'M4.5 12a7.5 7.5 0 1 0 2.4-5.5M4.5 4.5v3.5H8M12 8v4.5l3 2',
};
export function icon(name, size = 24) {
  const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg'), p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  for (const [k, v] of Object.entries({ viewBox: '0 0 24 24', width: size, height: size, fill: 'none', stroke: 'currentColor', 'stroke-width': size < 16 ? 2.2 : 1.7, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true' })) s.setAttribute(k, v);
  p.setAttribute('d', P[name]); s.append(p); return s;
}
/** The apps' little circle: empty, half, full, or filling as the film goes. */
export const pie = (cls) => Object.assign(document.createElement('span'), { className: 'pie ' + cls, ariaHidden: 'true' });
