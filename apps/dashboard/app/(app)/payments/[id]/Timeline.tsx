import { Icon, type IconComponent } from "@heitorschleder/trama";
import { Ban, CircleCheck, CircleX, Clock, PlusCircle, ShieldCheck, TimerOff, Undo2, Wallet } from "lucide-react";
import { formatDateTime } from "@/lib/dates";
import type { TimelineIcon, TimelineStep } from "@/lib/timeline";
import styles from "./timeline.module.css";

const ICONS: Record<TimelineIcon, IconComponent> = {
  created: PlusCircle,
  authorized: ShieldCheck,
  declined: CircleX,
  captured: CircleCheck,
  paid: Wallet,
  refunded: Undo2,
  voided: Ban,
  expired: TimerOff,
  waiting: Clock,
};

const STATE_TEXT: Record<TimelineStep["state"], string | null> = { done: null, failed: "Failed", pending: "Not yet" };

/** The payment's history as an ordered list; state is in the text and the icon, colour only repeats it. */
export function Timeline({ steps }: { steps: TimelineStep[] }) {
  return (
    <ol className={styles.timeline}>
      {steps.map((step) => (
        <li key={step.key} className={`${styles.step} ${styles[step.state]}`}>
          <span className={styles.marker}>
            <Icon icon={ICONS[step.icon]} />
          </span>
          <div className={styles.body}>
            <p className={styles.label}>
              {step.label}
              {STATE_TEXT[step.state] && <span className="tr-visually-hidden"> ({STATE_TEXT[step.state]})</span>}
            </p>
            {step.detail && <p className={styles.detail}>{step.detail}</p>}
            {step.at && (
              <time dateTime={step.at} className={styles.time}>
                {formatDateTime(step.at, { seconds: true })}
              </time>
            )}
          </div>
        </li>
      ))}
    </ol>
  );
}
