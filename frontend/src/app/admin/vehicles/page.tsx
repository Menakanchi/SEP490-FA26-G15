import type { Metadata } from "next";
import { Suspense } from "react";
import { AuthGate } from "@/components/AuthGate";
import { AdminVehiclesTable } from "@/components/admin/AdminVehiclesTable";
export const metadata: Metadata = { title: "Model xe" };

export default function Page() {
  return <AuthGate allowedRoles={["admin"]}><Suspense fallback={<p role="status">Đang tải dữ liệu quản trị…</p>}><AdminVehiclesTable /></Suspense></AuthGate>;
}
