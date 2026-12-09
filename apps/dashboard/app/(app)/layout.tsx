import { Avatar, ColorSchemeToggle, Icon } from "@heitorschleder/trama";
import { LogOut } from "lucide-react";
import type { ReactNode } from "react";
import { Sandbox } from "@/components/Sandbox";
import { VintemBrand } from "@/components/VintemMark";
import { getMerchant } from "@/lib/api";
import { ROLE_LABELS } from "@/lib/roles";
import { signOut } from "./actions";
import { NavLinks } from "./NavLinks";
import styles from "./shell.module.css";

export default async function AppLayout({ children }: { children: ReactNode }) {
  const merchant = await getMerchant();
  const person = merchant.user?.name ?? merchant.name;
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
            <Avatar name={person} decorative />
            <span className={styles.who}>
              <span className={styles.merchantName} title={person}>
                {person}
              </span>
              <span className={styles.role} title={merchant.name}>
                {merchant.user && `${ROLE_LABELS[merchant.user.role]} · `}
                {merchant.name}
              </span>
            </span>
          </div>
          <div className={styles.scheme}>
            <ColorSchemeToggle label="Theme" />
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
