"use client";

import controls from "@/components/controls.module.css";

/** Shown when a page cannot load, typically because the payments service is down. */
export default function AppError({ retry }: { error: Error & { digest?: string }; retry: () => void }) {
  return (
    <section className="stack" aria-labelledby="error-title">
      <h1 id="error-title">This page could not load</h1>
      <p className="muted">
        The dashboard could not get data from the payments service. If you run Vintém with Docker Compose, check that
        the <code>payments</code> container is up, then try again.
      </p>
      <div>
        <button type="button" onClick={retry} className={`${controls.button} ${controls.secondary}`}>
          Try again
        </button>
      </div>
    </section>
  );
}
