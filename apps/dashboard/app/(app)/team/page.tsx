import { Avatar, EmptyState, PageHeader, StatusBadge } from "@heitorschleder/trama";
import { Eye, MailPlus, ShieldCheck } from "lucide-react";
import type { Metadata } from "next";
import { ViewerNotice } from "@/components/ViewerNotice";
import { api, getMerchant } from "@/lib/api";
import { formatDateTime } from "@/lib/dates";
import { canChange, ROLE_LABELS } from "@/lib/roles";
import type { Role, Team } from "@/lib/types";
import { InviteForm } from "./InviteForm";
import { RemoveMemberButton } from "./RemoveMemberButton";
import { RevokeInviteButton } from "./RevokeInviteButton";
import styles from "./team.module.css";

export const metadata: Metadata = { title: "Team" };

function RoleBadge({ role }: { role: Role }) {
  return <StatusBadge label={ROLE_LABELS[role]} tone={role === "OWNER" ? "info" : "neutral"} icon={role === "OWNER" ? ShieldCheck : Eye} />;
}

export default async function TeamPage() {
  const [merchant, team] = await Promise.all([getMerchant(), api<Team>("/team")]);
  const owner = canChange(merchant);

  return (
    <>
      <PageHeader
        title="Team"
        description="People who sign in to this dashboard. Owners change payments, keys, webhooks and the team; viewers only read."
      />

      {owner ? (
        <section className="tr-panel" aria-labelledby="invite">
          <h2 id="invite" className={styles.subhead}>
            Invite someone
          </h2>
          <InviteForm />
        </section>
      ) : (
        <ViewerNotice>Only owners can invite or remove people.</ViewerNotice>
      )}

      <section className="tr-section" aria-labelledby="members">
        <h2 id="members">Members</h2>
        <div className="tr-table-wrap">
          <table className={`tr-table ${styles.table}`}>
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">E-mail</th>
                <th scope="col">Role</th>
                <th scope="col">Joined</th>
                <th scope="col">
                  <span className="tr-visually-hidden">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {team.members.map((member) => (
                <tr key={member.id}>
                  <td>
                    <span className={styles.person}>
                      <Avatar name={member.name} decorative />
                      <span>
                        {member.name}
                        {member.you && <span className={styles.you}>You</span>}
                        <span className={styles.mobileEmail}>{member.email}</span>
                      </span>
                    </span>
                  </td>
                  <td>{member.email}</td>
                  <td className="nowrap">
                    <RoleBadge role={member.role} />
                  </td>
                  <td className="nowrap">{formatDateTime(member.createdAt)}</td>
                  <td>{owner && !member.you && <RemoveMemberButton userId={member.id} name={member.name} />}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      <section className="tr-section" aria-labelledby="invites">
        <h2 id="invites">Pending invites</h2>
        {team.invites.length === 0 ? (
          <EmptyState icon={MailPlus} title="No pending invites">
            {owner
              ? "Invite someone above. Invites that are accepted, revoked or expired leave this list."
              : "An owner can invite people from this page."}
          </EmptyState>
        ) : (
          <div className="tr-table-wrap">
            <table className={`tr-table ${styles.table}`}>
              <thead>
                <tr>
                  <th scope="col">E-mail</th>
                  <th scope="col">Sent</th>
                  <th scope="col">Role</th>
                  <th scope="col">Expires</th>
                  <th scope="col">
                    <span className="tr-visually-hidden">Actions</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {team.invites.map((invite) => (
                  <tr key={invite.id}>
                    <td>{invite.email}</td>
                    <td className="nowrap">{formatDateTime(invite.createdAt)}</td>
                    <td className="nowrap">
                      <RoleBadge role={invite.role} />
                    </td>
                    <td className="nowrap">{formatDateTime(invite.expiresAt)}</td>
                    <td>{owner && <RevokeInviteButton inviteId={invite.id} email={invite.email} />}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </>
  );
}
