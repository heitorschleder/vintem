import type { ReactNode } from "react";
import { SandboxTag } from "@/components/SandboxTag";
import controls from "@/components/controls.module.css";
import { getMerchant } from "@/lib/api";
import { signOut } from "./actions";
import { NavLinks } from "./NavLinks";
import styles from "./shell.module.css";

export default async function AppLayout({ children }: { children: ReactNode }) {
  const merchant = await getMerchant();
  return (
    <div className={styles.shell}>
      <header className={styles.sidebar}>
        <div className={styles.brand}>
          <span>Vintém</span>
          <SandboxTag />
        </div>
        <nav aria-label="Main" className={styles.navWrap}>
          <NavLinks />
        </nav>
        <div className={styles.account}>
          <span className={styles.merchant} title={merchant.name}>
            {merchant.name}
          </span>
          <form action={signOut}>
            <button type="submit" className={`${controls.button} ${controls.secondary}`}>
              Sign out
            </button>
          </form>
        </div>
      </header>
      <main className={styles.content}>{children}</main>
    </div>
  );
}
