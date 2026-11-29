"use client";

import { LoadError } from "@/components/LoadError";

/** The signed-in shell itself failed (it loads the merchant), so there is no navigation to keep. */
export default function RootError({ retry }: { error: Error & { digest?: string }; retry: () => void }) {
  return (
    <main className="standalone">
      <LoadError retry={retry} />
    </main>
  );
}
