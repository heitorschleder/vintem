import { Notice } from "@heitorschleder/trama";
import { Sandbox } from "@/components/Sandbox";
import { VintemBrand } from "@/components/VintemMark";
import styles from "./pay.module.css";

export default function PaymentLinkNotFound() {
  return (
    <main className={styles.page}>
      <div className={styles.panel}>
        <div className={styles.brand}>
          <VintemBrand />
          <Sandbox />
        </div>
        <h1 className={styles.title}>Payment link not found</h1>
        <Notice tone="error">This payment link does not exist. Check the address with whoever sent it to you.</Notice>
      </div>
    </main>
  );
}
