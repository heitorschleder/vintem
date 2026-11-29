import Link from "next/link";
import type { ReactNode } from "react";
import styles from "./PageHeader.module.css";

export function PageHeader({
  title,
  description,
  back,
  badge,
  children,
}: {
  title: ReactNode;
  badge?: ReactNode;
  description?: ReactNode;
  back?: { href: string; label: string };
  children?: ReactNode;
}) {
  return (
    <div className={styles.header}>
      <div className={styles.titles}>
        {back && (
          <Link href={back.href} className={styles.back}>
            ← {back.label}
          </Link>
        )}
        <div className={styles.titleRow}>
          <h1>{title}</h1>
          {badge}
        </div>
        {description && <p className={styles.description}>{description}</p>}
      </div>
      {children}
    </div>
  );
}
