const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Payments API ids are UUIDs; anything else never reaches an API path. */
export function isUuid(value: string): boolean {
  return UUID.test(value);
}
