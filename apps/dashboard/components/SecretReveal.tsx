import { CopyButton } from "./CopyButton";
import styles from "./SecretReveal.module.css";

/** A credential the API returns once. The dashboard shows it here and nowhere else. */
export function SecretReveal({ title, secret }: { title: string; secret: string }) {
  return (
    <div className={styles.reveal} role="status">
      <strong>{title}</strong>
      <div className={styles.value}>
        <code>{secret}</code>
        <CopyButton value={secret} />
      </div>
      <span>Store it now. It is not shown again.</span>
    </div>
  );
}
