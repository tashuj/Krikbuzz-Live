const PALETTE = { India: '#1f6feb', Australia: '#f2b705' };

/** Stable team colour: known teams first, otherwise hashed from the name. */
export function teamColor(name = '') {
  if (PALETTE[name]) return PALETTE[name];
  let h = 0;
  for (const c of name) h = (h * 31 + c.charCodeAt(0)) % 360;
  return `hsl(${h} 70% 50%)`;
}

export const initials = (n = '') => {
  const w = n.split(/\s+/).filter(Boolean);
  return w.length === 1 ? w[0].slice(0, 3).toUpperCase() : w.slice(0, 2).map((x) => x[0].toUpperCase()).join('');
};

export const plural = (n, one, many = one + 's') => `${n} ${n === 1 ? one : many}`;

/** The server's innings counter grows forever (the demo loops); show 1 or 2 within the round. */
export const inn = (n) => ((n - 1) % 2) + 1;
