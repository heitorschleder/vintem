/**
 * Money helpers. Amounts are integers in minor units (2500 = R$ 25,00), as in the payments API.
 * Parsing and formatting work on digit strings, never on floating-point values.
 */

const SYMBOLS: Record<string, string> = { BRL: "R$" };

/** Largest whole-unit part accepted from a form: R$ 9.999.999.999.999,99 stays a safe integer. */
const MAX_WHOLE_DIGITS = 13;

export function formatMinor(minor: number, currency: string): string {
  if (!Number.isSafeInteger(minor)) {
    throw new RangeError(`amount must be a safe integer in minor units, got ${minor}`);
  }
  const sign = minor < 0 ? "-" : "";
  const digits = String(Math.abs(minor)).padStart(3, "0");
  const whole = digits.slice(0, -2).replace(/\B(?=(\d{3})+(?!\d))/g, ".");
  const cents = digits.slice(-2);
  return `${sign}${SYMBOLS[currency] ?? currency} ${whole},${cents}`;
}

export type ParsedAmount = { ok: true; minor: number } | { ok: false; error: string };

const INVALID = "Enter an amount such as 20,00 or 1.234,56.";

/**
 * Reads an amount typed by a person. The last "," or "." followed by one or two digits is the
 * decimal separator; any other separator must be "." between groups of three digits.
 * "12,345" is rejected rather than guessed.
 */
export function parseAmount(input: string): ParsedAmount {
  const text = input.trim().replace(/^R\$\s*/, "");
  if (text === "") return { ok: false, error: "Enter an amount." };
  if (!/^[0-9.,]+$/.test(text)) return { ok: false, error: INVALID };

  const decimal = /[.,](\d{1,2})$/.exec(text);
  const wholePart = decimal ? text.slice(0, decimal.index) : text;
  const fraction = decimal ? decimal[1]!.padEnd(2, "0") : "00";

  const grouped = /^\d{1,3}(\.\d{3})+$/.test(wholePart);
  if (!grouped && !/^\d+$/.test(wholePart)) return { ok: false, error: INVALID };
  const whole = wholePart.replaceAll(".", "").replace(/^0+(?=\d)/, "");
  if (whole.length > MAX_WHOLE_DIGITS) return { ok: false, error: "That amount is too large." };

  const minor = Number(whole + fraction);
  if (minor === 0) return { ok: false, error: "Enter an amount greater than zero." };
  return { ok: true, minor };
}
