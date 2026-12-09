import { Field, Icon, Input, Select } from "@heitorschleder/trama";
import { Download, ListFilter } from "lucide-react";
import Link from "next/link";
import { filterSearch, hasFilters, METHODS, STATUSES, type PaymentFilters } from "@/lib/filters";
import { statusLabel } from "@/lib/payments";
import styles from "./payments.module.css";

const METHOD_LABELS = { PIX: "Pix", CARD: "Card" } as const;

/**
 * A GET form, so the filters live in the address: the pager and the CSV export read the same ones.
 * The export is a plain link to the route handler, which streams the file (Content-Disposition makes it
 * a download). No `download` attribute: a signed-out visitor must follow the redirect to sign in.
 */
export function Filters({ filters }: { filters: PaymentFilters }) {
  const search = filterSearch(filters);
  return (
    <div className={styles.filters}>
      <form method="get" action="/payments" className={styles.filterForm} aria-label="Filter payments">
        <Field id="filter-from" label="Created from">
          {(control) => <Input {...control} type="date" name="from" defaultValue={filters.from} />}
        </Field>
        <Field id="filter-to" label="To">
          {(control) => <Input {...control} type="date" name="to" defaultValue={filters.to} />}
        </Field>
        <Field id="filter-method" label="Method">
          {(control) => (
            <Select {...control} name="method" defaultValue={filters.method ?? ""}>
              <option value="">All methods</option>
              {METHODS.map((method) => (
                <option key={method} value={method}>
                  {METHOD_LABELS[method]}
                </option>
              ))}
            </Select>
          )}
        </Field>
        <Field id="filter-status" label="Status">
          {(control) => (
            <Select {...control} name="status" defaultValue={filters.status ?? ""}>
              <option value="">All statuses</option>
              {STATUSES.map((status) => (
                <option key={status} value={status}>
                  {statusLabel(status)}
                </option>
              ))}
            </Select>
          )}
        </Field>
        <div className={styles.filterActions}>
          <button type="submit" className="tr-button tr-button--primary">
            <Icon icon={ListFilter} />
            Filter
          </button>
          {hasFilters(filters) && (
            <Link href="/payments" className="tr-button tr-button--secondary">
              Clear
            </Link>
          )}
        </div>
      </form>
      <a href={`/payments/export${search ? `?${search}` : ""}`} className="tr-button tr-button--secondary">
        <Icon icon={Download} />
        Export CSV
      </a>
    </div>
  );
}
