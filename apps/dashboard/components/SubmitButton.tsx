"use client";

import type { ReactNode } from "react";
import { useFormStatus } from "react-dom";
import styles from "./controls.module.css";

type Variant = "primary" | "secondary" | "danger" | "dangerSolid";

/** A submit button that is disabled while its form's action runs, so one click sends one request. */
export function SubmitButton({
  children,
  pendingLabel,
  variant = "primary",
}: {
  children: ReactNode;
  pendingLabel: string;
  variant?: Variant;
}) {
  const { pending } = useFormStatus();
  return (
    <button type="submit" className={`${styles.button} ${styles[variant]}`} disabled={pending} aria-disabled={pending}>
      {pending ? pendingLabel : children}
    </button>
  );
}
