import type { Metadata } from "next";
import { PageHeader } from "@/components/PageHeader";
import { StatusBadge } from "@/components/StatusBadge";
import table from "@/components/table.module.css";
import { api, getMerchant } from "@/lib/api";
import { formatDateTime } from "@/lib/dates";
import type { ApiKey, DataList } from "@/lib/types";
import { CreateKeyForm } from "./CreateKeyForm";
import { RevokeKeyButton } from "./RevokeKeyButton";
import styles from "./api-keys.module.css";

export const metadata: Metadata = { title: "API keys" };

export default async function ApiKeysPage() {
  const [merchant, keys] = await Promise.all([getMerchant(), api<DataList<ApiKey>>("/api-keys")]);
  const active = keys.data.filter((key) => !key.revokedAt);
  const revoked = keys.data.filter((key) => key.revokedAt);

  return (
    <>
      <PageHeader
        title="API keys"
        description="Your servers call the payments API with these keys. Each key has full access to your account."
      />

      <section className="panel" aria-labelledby="new-key">
        <h2 id="new-key" className={styles.subhead}>
          Create a key
        </h2>
        <CreateKeyForm />
      </section>

      <section className="section" aria-labelledby="keys">
        <h2 id="keys">Keys</h2>
        <div className={table.wrap}>
          <table className={`${table.table} ${styles.table}`}>
            <thead>
              <tr>
                <th scope="col">Label</th>
                <th scope="col">Key</th>
                <th scope="col">Created</th>
                <th scope="col">Last used</th>
                <th scope="col">Status</th>
                <th scope="col">
                  <span className="visually-hidden">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {[...active, ...revoked].map((key) => {
                const isSessionKey = key.id === merchant.apiKeyId;
                return (
                  <tr key={key.id}>
                    <td>
                      {key.label}
                      {isSessionKey && <span className={styles.session}>This session</span>}
                      <span className={`mono ${styles.mobileHint}`}>vk_test_…{key.hint}</span>
                    </td>
                    <td className="mono">vk_test_…{key.hint}</td>
                    <td className={table.nowrap}>{formatDateTime(key.createdAt)}</td>
                    <td className={table.nowrap}>{key.lastUsedAt ? formatDateTime(key.lastUsedAt) : "Never"}</td>
                    <td className={table.nowrap}>
                      {key.revokedAt ? (
                        <StatusBadge label={`Revoked ${formatDateTime(key.revokedAt)}`} tone="neutral" />
                      ) : (
                        <StatusBadge label="Active" tone="success" />
                      )}
                    </td>
                    <td>
                      {!key.revokedAt && active.length > 1 && (
                        <RevokeKeyButton keyId={key.id} label={key.label} isSessionKey={isSessionKey} />
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {active.length === 1 && (
          <p className={`muted ${styles.note}`}>
            Your only active key cannot be revoked. Create another one first.
          </p>
        )}
      </section>
    </>
  );
}
