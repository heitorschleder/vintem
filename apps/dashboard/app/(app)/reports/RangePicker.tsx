import { Field, Icon, Input } from "@heitorschleder/trama";
import { CalendarRange } from "lucide-react";
import Link from "next/link";
import { PRESETS, presetRange, type DateRange } from "@/lib/range";
import styles from "./reports.module.css";

/** A plain GET form, so the range lives in the address and a report can be bookmarked or shared. */
export function RangePicker({ range, today }: { range: DateRange; today: string }) {
  return (
    <div className={styles.picker}>
      <form method="get" action="/reports" className={styles.range} aria-label="Date range">
        <Field id="from" label="From">
          {(control) => <Input {...control} type="date" name="from" defaultValue={range.from} max={today} required />}
        </Field>
        <Field id="to" label="To">
          {(control) => <Input {...control} type="date" name="to" defaultValue={range.to} required />}
        </Field>
        <button type="submit" className="tr-button tr-button--primary">
          <Icon icon={CalendarRange} />
          Show
        </button>
      </form>
      <nav aria-label="Quick ranges" className={styles.presets}>
        {PRESETS.map((days) => {
          const preset = presetRange(days, today);
          const current = preset.from === range.from && preset.to === range.to;
          return (
            <Link
              key={days}
              href={`/reports?from=${preset.from}&to=${preset.to}`}
              className={`tr-button tr-button--secondary ${current ? styles.presetCurrent : ""}`}
              aria-current={current ? "page" : undefined}
            >
              Last {days} days
            </Link>
          );
        })}
      </nav>
    </div>
  );
}
