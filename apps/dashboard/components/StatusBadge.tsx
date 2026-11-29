import type { Tone } from "@/lib/payments";
import styles from "./StatusBadge.module.css";

/** A status as text on a tinted background; the colour only repeats what the label says. */
export function StatusBadge({ label, tone }: { label: string; tone: Tone }) {
  return <span className={`${styles.badge} ${styles[tone]}`}>{label}</span>;
}
