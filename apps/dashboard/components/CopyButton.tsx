"use client";

import { useState } from "react";
import styles from "./controls.module.css";

/** Copies a value the merchant needs elsewhere (a new key, a signing secret, a Pix code). */
export function CopyButton({ value, label = "Copy" }: { value: string; label?: string }) {
  const [state, setState] = useState<"idle" | "copied" | "failed">("idle");

  async function copy() {
    try {
      await navigator.clipboard.writeText(value);
      setState("copied");
    } catch {
      setState("failed");
    }
  }

  return (
    <button type="button" onClick={copy} className={`${styles.button} ${styles.secondary}`} aria-live="polite">
      {state === "copied" ? "Copied" : state === "failed" ? "Copy failed — select the text" : label}
    </button>
  );
}
