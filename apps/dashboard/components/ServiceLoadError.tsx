"use client";

import { LoadError } from "@heitorschleder/trama";

/** A page whose data the payments service did not return, with the one thing worth checking. */
export function ServiceLoadError({ retry }: { retry: () => void }) {
  return (
    <LoadError retry={retry}>
      The dashboard could not get data from the payments service. If you run Vintém with Docker Compose, check that the{" "}
      <code>payments</code> container is up, then try again.
    </LoadError>
  );
}
