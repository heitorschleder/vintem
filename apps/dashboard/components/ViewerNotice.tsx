import { Icon, Notice } from "@heitorschleder/trama";
import { Eye } from "lucide-react";
import type { ReactNode } from "react";

/** Stands where an owner sees a form or button: says why it is missing and who can do it. */
export function ViewerNotice({ children }: { children: ReactNode }) {
  return (
    <Notice tone="info">
      <span className="tr-row">
        <Icon icon={Eye} />
        <span>
          You have viewer access. {children}
        </span>
      </span>
    </Notice>
  );
}
