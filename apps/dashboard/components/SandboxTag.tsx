import styles from "./SandboxTag.module.css";

/** Marks the environment: nothing in this dashboard moves real money. */
export function SandboxTag() {
  return (
    <span className={styles.tag} title="Sandbox environment: no real money moves">
      Sandbox
    </span>
  );
}
