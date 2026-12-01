"use client";

import { ServiceLoadError } from "@/components/ServiceLoadError";

/** The signed-in shell itself failed (it loads the merchant), so there is no navigation to keep. */
export default function RootError({ retry }: { error: Error & { digest?: string }; retry: () => void }) {
  return (
    <main className="standalone">
      <ServiceLoadError retry={retry} />
    </main>
  );
}
