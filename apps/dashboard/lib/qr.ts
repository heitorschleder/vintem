import QRCode from "qrcode";

/**
 * The QR symbol of {@code text} as rows of dark (true) and light modules, computed in-process: no
 * service ever sees the Pix code. Error correction M, what Pix apps print.
 */
export function qrMatrix(text: string): boolean[][] {
  const { modules } = QRCode.create(text, { errorCorrectionLevel: "M" });
  const rows: boolean[][] = [];
  for (let r = 0; r < modules.size; r++) {
    const row: boolean[] = [];
    for (let c = 0; c < modules.size; c++) row.push(Boolean(modules.get(r, c)));
    rows.push(row);
  }
  return rows;
}

/** One SVG path with a 1 × 1 square per dark module, in module units. */
export function qrPath(matrix: boolean[][]): string {
  let path = "";
  matrix.forEach((row, y) =>
    row.forEach((dark, x) => {
      if (dark) path += `M${x} ${y}h1v1h-1z`;
    }),
  );
  return path;
}
