"use client";

import { ServiceLoadError } from "@/components/ServiceLoadError";

/** A page failed; the navigation around it still works. */
export default function AppError({ retry }: { error: Error & { digest?: string }; retry: () => void }) {
  return <ServiceLoadError retry={retry} />;
}
