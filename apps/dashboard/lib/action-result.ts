import { ApiError } from "./payments-client";
import { problemMessage } from "./problems";

/** What a form's server action reports back to the form. */
export type ActionResult = { status: "idle" } | { status: "error"; message: string } | { status: "done"; message: string };

export const IDLE: ActionResult = { status: "idle" };

export function failed(message: string): ActionResult {
  return { status: "error", message };
}

export function done(message: string): ActionResult {
  return { status: "done", message };
}

/** Turns an API error into a message on the form; anything else (including redirects) propagates. */
export function fromError(error: unknown): ActionResult {
  if (error instanceof ApiError) return failed(problemMessage(error));
  throw error;
}

export function formText(form: FormData, name: string): string {
  const value = form.get(name);
  return typeof value === "string" ? value.trim() : "";
}

/** A create action whose response holds a secret shown once: it lives only in this result. */
export type CreateResult = ActionResult | { status: "created"; label: string; secret: string };
