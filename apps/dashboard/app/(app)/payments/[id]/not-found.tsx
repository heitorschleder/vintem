import Link from "next/link";

export default function PaymentNotFound() {
  return (
    <section className="tr-stack">
      <h1>Payment not found</h1>
      <p className="tr-muted">No payment with this ID belongs to your account.</p>
      <Link href="/payments">Back to payments</Link>
    </section>
  );
}
