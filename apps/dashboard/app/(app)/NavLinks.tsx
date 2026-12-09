"use client";

import { NavItem } from "@heitorschleder/trama";
import { ChartLine, CreditCard, KeyRound, Link2, Users, Webhook } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import styles from "./shell.module.css";

const LINKS = [
  { href: "/payments", label: "Payments", icon: CreditCard },
  { href: "/payment-links", label: "Payment links", icon: Link2 },
  { href: "/reports", label: "Reports", icon: ChartLine },
  { href: "/webhooks", label: "Webhooks", icon: Webhook },
  { href: "/api-keys", label: "API keys", icon: KeyRound },
  { href: "/team", label: "Team", icon: Users },
] as const;

export function NavLinks() {
  const pathname = usePathname();
  return (
    <ul className={styles.nav}>
      {LINKS.map(({ href, label, icon }) => (
        <li key={href}>
          <NavItem
            href={href}
            label={label}
            icon={icon}
            linkAs={Link}
            active={pathname === href || pathname.startsWith(`${href}/`)}
          />
        </li>
      ))}
    </ul>
  );
}
