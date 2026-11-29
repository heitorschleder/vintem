"use client";

import { LoadError } from "@/components/LoadError";

/** A page failed; the navigation around it still works. */
export default function AppError({ retry }: { error: Error & { digest?: string }; retry: () => void }) {
  return <LoadError retry={retry} />;
}
