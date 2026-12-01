/**
 * The Vintém logo mark: a coin with a V cut into it ("vintém" is an old Portuguese coin).
 * Drawn in currentColor, so it takes the accent from its parent; hidden from screen readers because
 * the word "Vintém" is always written next to it.
 */
export function VintemMark({ size = 24 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true" focusable="false">
      <circle cx="12" cy="12" r="10.25" stroke="currentColor" strokeWidth="1.5" />
      <circle cx="12" cy="12" r="7.5" stroke="currentColor" strokeWidth="1" strokeOpacity="0.45" />
      <path d="M8.25 8.25 12 16l3.75-7.75" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

/** Mark and name together, the way the product is shown in the shell and on sign-in. */
export function VintemBrand() {
  return (
    <span className="brand">
      <span className="brand__mark">
        <VintemMark />
      </span>
      <span className="brand__name">Vintém</span>
    </span>
  );
}
