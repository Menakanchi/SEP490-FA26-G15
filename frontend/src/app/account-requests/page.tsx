"use client";

import { Suspense } from "react";
import { AuthGate } from "@/components/AuthGate";
import { ManagerAccountRequests } from "@/components/account/ManagerAccountRequests";

export default function AccountRequestsPage() {
  return <AuthGate allowedRoles={["manager"]}><Suspense fallback={<p role="status">Đang tải yêu cầu…</p>}>
    <ManagerAccountRequests />
  </Suspense></AuthGate>;
}
