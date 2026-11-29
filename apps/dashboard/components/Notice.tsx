import type { ReactNode } from "react";
import styles from "./Notice.module.css";

/** Feedback after an action. Errors are announced immediately; other notices politely. */
export function Notice({ tone, children }: { tone: "error" | "success" | "info"; children: ReactNode }) {
  return (
    <div className={`${styles.notice} ${styles[tone]}`} role={tone === "error" ? "alert" : "status"}>
      {children}
    </div>
  );
}
