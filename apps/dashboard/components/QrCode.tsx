import { qrMatrix, qrPath } from "@/lib/qr";

/** The quiet zone every QR reader expects around the symbol, in modules. */
const QUIET = 4;

/**
 * A QR code drawn as SVG on the server. Always dark on white, in both colour schemes: scanners
 * read inverted codes poorly.
 */
export function QrCode({ value, label, size = 224 }: { value: string; label: string; size?: number }) {
  const matrix = qrMatrix(value);
  const extent = matrix.length + QUIET * 2;
  return (
    <svg
      role="img"
      aria-label={label}
      width={size}
      height={size}
      viewBox={`${-QUIET} ${-QUIET} ${extent} ${extent}`}
      shapeRendering="crispEdges"
    >
      <rect x={-QUIET} y={-QUIET} width={extent} height={extent} fill="#fff" />
      <path d={qrPath(matrix)} fill="#000" />
    </svg>
  );
}
