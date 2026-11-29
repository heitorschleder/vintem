"use client";

import { useActionState } from "react";
import { Notice } from "@/components/Notice";
import { SecretReveal } from "@/components/SecretReveal";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import { IDLE, type CreateResult } from "@/lib/action-result";
import { addEndpoint } from "./actions";
import styles from "./webhooks.module.css";

/**
 * Stays mounted when the limit is reached: adding the last allowed endpoint re-renders the page at
 * the limit, and the signing secret in this form's state must survive that.
 */
export function AddEndpointForm({ atLimit, limit }: { atLimit: boolean; limit: number }) {
  const [state, action] = useActionState<CreateResult, FormData>(addEndpoint, IDLE);
  return (
    <form action={action} className="stack">
      {atLimit ? (
        <p className="muted">You have {limit} endpoints, the most allowed. Delete one to add another.</p>
      ) : (
        <div className={controls.row}>
          <div className={`${controls.field} ${styles.urlField}`}>
            <label htmlFor="endpoint-url" className={controls.label}>
              Endpoint URL
            </label>
            <input
              id="endpoint-url"
              name="url"
              type="url"
              required
              autoComplete="off"
              spellCheck={false}
              className={`${controls.input} mono`}
              aria-describedby="endpoint-url-hint"
              aria-invalid={state.status === "error" ? true : undefined}
            />
            <span id="endpoint-url-hint" className={controls.hint}>
              Receives every payment event as a signed POST. From Docker Compose, your machine is{" "}
              <code>host.docker.internal</code>.
            </span>
          </div>
          <div className={styles.submit}>
            <SubmitButton pendingLabel="Adding…">Add endpoint</SubmitButton>
          </div>
        </div>
      )}
      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      {state.status === "created" && (
        <SecretReveal title={`Signing secret for ${state.label}`} secret={state.secret} />
      )}
    </form>
  );
}
