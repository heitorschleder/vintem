import { Avatar, Icon } from "@heitorschleder/trama";
import { LogOut } from "lucide-react";
import type { ReactNode } from "react";
import { Sandbox } from "@/components/Sandbox";
import { VintemBrand } from "@/components/VintemMark";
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
          <VintemBrand />
          <Sandbox />
        </div>
        <nav aria-label="Main" className={styles.navWrap}>
          <NavLinks />
        </nav>
        <div className={styles.account}>
          <div className={styles.merchant}>
            <Avatar name={merchant.name} decorative />
            <span className={styles.merchantName} title={merchant.name}>
              {merchant.name}
            </span>
          </div>
          <form action={signOut}>
            <button type="submit" className={`tr-button tr-button--secondary ${styles.signOut}`}>
              <Icon icon={LogOut} />
              <span className={styles.signOutLabel}>Sign out</span>
            </button>
          </form>
        </div>
      </header>
      <main className={styles.content}>{children}</main>
    </div>
  );
}
