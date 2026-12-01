import { SandboxTag } from "@heitorschleder/trama";

/** The dashboard's environment label: everything here is sandbox data. */
export function Sandbox() {
  return <SandboxTag description="Sandbox environment: no real money moves" />;
}
