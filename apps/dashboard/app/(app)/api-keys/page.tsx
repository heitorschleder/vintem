import { PageHeader, StatusBadge } from "@heitorschleder/trama";
import { Ban } from "lucide-react";
import type { Metadata } from "next";
import { ViewerNotice } from "@/components/ViewerNotice";
import { api, getMerchant } from "@/lib/api";
import { formatDateTime } from "@/lib/dates";
import { canChange } from "@/lib/roles";
import type { ApiKey, DataList } from "@/lib/types";
import { CreateKeyForm } from "./CreateKeyForm";
import { RevokeKeyButton } from "./RevokeKeyButton";
import styles from "./api-keys.module.css";

export const metadata: Metadata = { title: "API keys" };

export default async function ApiKeysPage() {
  const [merchant, keys] = await Promise.all([getMerchant(), api<DataList<ApiKey>>("/api-keys")]);
  const active = keys.data.filter((key) => !key.revokedAt);
  const revoked = keys.data.filter((key) => key.revokedAt);
  const owner = canChange(merchant);

  return (
    <>
      <PageHeader
        title="API keys"
        description="Your servers call the payments API with these keys. Each key has full access to your account."
      />

      {owner ? (
        <section className="tr-panel" aria-labelledby="new-key">
          <h2 id="new-key" className={styles.subhead}>
            Create a key
          </h2>
          <CreateKeyForm />
        </section>
      ) : (
        <ViewerNotice>Only owners can create or revoke keys.</ViewerNotice>
      )}

      <section className="tr-section" aria-labelledby="keys">
        <h2 id="keys">Keys</h2>
        <div className="tr-table-wrap">
          <table className={`tr-table ${styles.table}`}>
            <thead>
              <tr>
                <th scope="col">Label</th>
                <th scope="col">Key</th>
                <th scope="col">Created</th>
                <th scope="col">Last used</th>
                <th scope="col">Status</th>
                <th scope="col">
                  <span className="tr-visually-hidden">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {[...active, ...revoked].map((key) => {
                return (
                  <tr key={key.id}>
                    <td>
                      {key.label}
                      <span className={`tr-mono ${styles.mobileHint}`}>vk_test_…{key.hint}</span>
                    </td>
                    <td className="tr-mono">vk_test_…{key.hint}</td>
                    <td className="nowrap">{formatDateTime(key.createdAt)}</td>
                    <td className="nowrap">{key.lastUsedAt ? formatDateTime(key.lastUsedAt) : "Never"}</td>
                    <td className="nowrap">
                      {key.revokedAt ? (
                        <StatusBadge label={`Revoked ${formatDateTime(key.revokedAt)}`} tone="neutral" icon={Ban} />
                      ) : (
                        <StatusBadge label="Active" tone="success" />
                      )}
                    </td>
                    <td>
                      {owner && !key.revokedAt && active.length > 1 && <RevokeKeyButton keyId={key.id} label={key.label} />}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {owner && active.length === 1 && (
          <p className={`tr-muted ${styles.note}`}>
            Your only active key cannot be revoked. Create another one first.
          </p>
        )}
      </section>
    </>
  );
}
