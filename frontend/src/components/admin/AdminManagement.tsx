"use client";

import { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import { AuthGate } from "@/components/AuthGate";
import type { AdminResource } from "@/services/admin";
import { apiRequest } from "@/services/api";
import { AdminUserEditor } from "./AdminUserEditor";
import { AdminUsersTable } from "./AdminUsersTable";
import { AdminWorkspacesTable } from "./AdminWorkspacesTable";
import { AdminReferencesTable } from "./AdminReferencesTable";
import { WorkspaceRoleRequests } from "./WorkspaceRoleRequests";
import { AdminAccountRequests } from "./AdminAccountRequests";
import styles from "./AdminTable.module.css";

function UserManagement() {
  const params = useSearchParams();
  const tab = params.get("tab") === "requests" ? "requests" : "users";
  const rawId = Number(params.get("request_id"));
  const requestId = Number.isSafeInteger(rawId) && rawId > 0 ? rawId : null;
  const [pending, setPending] = useState<number | null>(null);
  useEffect(() => {
    let live = true;
    apiRequest<{ total: number }>("/vehicsim/admin/account-requests?page=0&size=1&status=PENDING")
      .then(data => { if (live) setPending(data.total); }).catch(() => { if (live) setPending(null); });
    return () => { live = false; };
  }, []);
  function setTab(next: "users" | "requests") {
    const query = new URLSearchParams(window.location.search);
    query.delete("request_id");
    if (next === "requests") query.set("tab", "requests"); else query.delete("tab");
    const text = query.toString();
    window.history.pushState(null, "", `/admin/users${text ? `?${text}` : ""}`);
  }
  function clearRequest() {
    const query = new URLSearchParams(window.location.search);
    query.delete("request_id");
    window.history.replaceState(null, "", `/admin/users?${query}`);
  }
  return <div className="flex min-w-0 flex-col gap-4">
    <nav aria-label="Quản trị tài khoản" className="flex flex-wrap gap-2">
      <button className={tab === "users" ? styles.primary : styles.button} aria-current={tab === "users" ? "page" : undefined} onClick={() => setTab("users")}>Danh sách tài khoản</button>
      <button className={tab === "requests" ? styles.primary : styles.button} aria-current={tab === "requests" ? "page" : undefined} onClick={() => setTab("requests")}>Yêu cầu cấp tài khoản{pending ? ` (${pending})` : ""}</button>
    </nav>
    {tab === "users" ? <AdminUsersTable renderEditor={props => <AdminUserEditor {...props} />} /> : <AdminAccountRequests initialRequestId={requestId} onPendingCountChange={setPending} onCloseRequest={clearRequest} />}
  </div>;
}

export function AdminManagement({ resource }: { resource: AdminResource }) {
  return <AuthGate allowedRoles={["admin"]}><Suspense fallback={<p role="status">Đang tải dữ liệu quản trị…</p>}>
    {resource === "users" ? <UserManagement />
      : resource === "workspaces" ? <div className="flex min-w-0 flex-col gap-6"><WorkspaceRoleRequests /><AdminWorkspacesTable /></div>
        : <AdminReferencesTable />}
  </Suspense></AuthGate>;
}
