import { Icon } from "@heitorschleder/trama";
import { CreditCard, QrCode } from "lucide-react";
import { methodLabel } from "@/lib/payments";
import type { Payment } from "@/lib/types";

/** The payment method as icon and text: "Pix" or "Card •••• 4242". */
export function MethodLabel({ payment }: { payment: Payment }) {
  return (
    <span className="method">
      <Icon icon={payment.method === "CARD" ? CreditCard : QrCode} />
      <span className="method__text">{methodLabel(payment)}</span>
    </span>
  );
}
