"use client";

import { useEffect, useRef, useState, type KeyboardEvent } from "react";
import Image from "next/image";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { ArrowUpRight, ChevronRight, Loader2, Menu, X } from "lucide-react";
import { useAuth } from "@/context/AuthContext";
import { VehicSimContextProvider } from "@/components/VehicSimContext";
import { NotificationBell } from "@/components/NotificationBell";
import { WorkspaceChatButton } from "@/components/workspace/WorkspaceChatButton";
import { VehicSimSidebar } from "@/components/VehicSimSidebar";
import { ProjectGate } from "@/components/project/ProjectShell";
import { ProjectJourneyProvider } from "@/components/project/ProjectJourneyContext";
import { initials, ROLE_LABELS } from "@/components/VehicSimUi";
import { jakarta } from "@/components/vehicsimFonts";
import { useSidebarCollapsed } from "@/components/SidebarCollapse";

/** Khung chung cho các trang sau đăng nhập. */
export function VehicSimShell({ children }: { children: React.ReactNode }) {
  const { isAuthenticated, isLoading, user } = useAuth();
  const router = useRouter();
  const pathname = usePathname();
  // Các màn nghiệp vụ thuộc quy trình kiểm thử không dành cho quản lý workspace.
  const managerDenied = user?.roleCode === "MANAGER" && (
    pathname === "/" || ["/projects", "/scenarios", "/analysis", "/aeb", "/validation", "/runs", "/my-work"].some(
      (prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`),
    )
  );
  const adminHome = user?.roleCode === "ADMIN" && pathname === "/";

  useEffect(() => {
    if (!isLoading && !isAuthenticated) router.replace("/login");
    else if (!isLoading && managerDenied) router.replace("/workspace");
    else if (!isLoading && adminHome) router.replace("/admin/users");
  }, [isLoading, isAuthenticated, managerDenied, adminHome, router]);

  if (isLoading || !isAuthenticated || managerDenied || adminHome) {
    return (
      <div className={`${jakarta.className} flex min-h-dvh w-full items-center justify-center bg-vehicsim-bg`}>
        <Loader2 aria-label="Đang tải phiên đăng nhập" className="size-6 motion-safe:animate-spin text-vehicsim-muted" />
      </div>
    );
  }

  return (
    <VehicSimContextProvider>
      <ProjectJourneyProvider>
        <WorkspaceFrame>{children}</WorkspaceFrame>
      </ProjectJourneyProvider>
    </VehicSimContextProvider>
  );
}

function WorkspaceFrame({ children }: { children: React.ReactNode }) {
  const { user, role } = useAuth();
  const pathname = usePathname();
  const [openMenuPath, setOpenMenuPath] = useState<string | null>(null);
  const menuButton = useRef<HTMLButtonElement>(null);
  const analysis = pathname === "/analysis/failures" || pathname.startsWith("/analysis/failures/");
  const menuOpen = openMenuPath === pathname;
  const [collapsed] = useSidebarCollapsed();
  const name = user?.full_name || user?.name || "";
  const roleLabel = ROLE_LABELS[role ?? ""];

  function onMenuKeyDown(event: KeyboardEvent<HTMLElement>) {
    if (event.key === "Escape" && menuOpen) {
      setOpenMenuPath(null);
      menuButton.current?.focus();
    }
  }

  return (
    <div data-analysis-shell={analysis || undefined} className={`${jakarta.className} vehicsim-shell flex min-h-dvh w-full flex-col bg-vehicsim-bg text-vehicsim-ink`}>
      <header className="sticky top-0 z-40 flex items-center justify-between border-b border-slate-800 bg-[#0f141c] text-white px-3 py-2 sm:px-6 lg:pl-0 lg:pr-8 print:hidden shadow-sm">
        <a href="#vehicsim-content" onClick={(event) => {
          const content = document.getElementById("vehicsim-content");
          if (content) {
            event.preventDefault();
            content.focus({ preventScroll: true });
            content.scrollIntoView({ block: "start" });
          }
        }} className="sr-only focus:not-sr-only focus:absolute focus:left-3 focus:top-3 focus:z-50 focus:rounded-lg focus:bg-slate-900 focus:p-3 text-white">
          Đến nội dung chính
        </a>
        <Link aria-label="VehicSim" href={user?.roleCode === "MANAGER" ? "/workspace" : user?.roleCode === "ADMIN" ? "/admin/users" : "/"} className={`inline-flex min-h-11 shrink-0 items-center gap-1 font-bold transition-[width] sm:gap-2.5 ${collapsed ? "lg:w-[72px] lg:px-[23px]" : "lg:w-[272px] lg:px-6"}`}>
          <Image src="/vehicsim/logo.svg" alt="" width={26} height={26} />
          <span className={`hidden min-[400px]:inline text-[18px] font-black tracking-tight text-white underline underline-offset-4 ${collapsed ? "lg:sr-only" : ""}`}>VehicSim</span>
          <ChevronRight aria-hidden data-nav-indicator className="size-3 shrink-0 text-slate-300" />
        </Link>
        <div className="ml-auto flex items-center gap-1 sm:gap-2">
          <WorkspaceChatButton />
          <NotificationBell />
          {/* Chỉ hiện avatar; họ tên và vai trò ở tooltip để header gọn (nhãn "Hồ sơ cá nhân" giữ cho test UI). */}
          <Link href="/profile" aria-label="Hồ sơ cá nhân" title={roleLabel ? `${name} · ${roleLabel}` : name} className="relative flex min-h-10 min-w-10 items-center justify-center rounded-lg px-1.5 text-white transition-colors hover:bg-white/10">
            {user?.avatar_url ? (
              // eslint-disable-next-line @next/next/no-img-element -- ảnh đại diện người dùng
              <img
                src={user.avatar_url}
                alt=""
                className="size-8 shrink-0 rounded-full object-cover ring-1 ring-white/30"
              />
            ) : (
              <span aria-hidden className="grid size-8 shrink-0 place-items-center rounded-full bg-emerald-500/20 text-[12px] font-bold text-emerald-400 ring-1 ring-emerald-400/40">{initials(name)}</span>
            )}
            <ArrowUpRight aria-hidden data-nav-indicator className="absolute bottom-0 right-0 size-3 rounded bg-slate-900 text-white" />
          </Link>
          <button type="button" ref={menuButton} onKeyDown={onMenuKeyDown}
            aria-label="Menu" aria-expanded={menuOpen} aria-controls="vehicsim-navigation"
            onClick={() => setOpenMenuPath(menuOpen ? null : pathname)}
            className="inline-flex min-h-10 min-w-10 shrink-0 items-center justify-center gap-1.5 rounded-lg border border-slate-700 bg-slate-900 px-2.5 text-[13px] font-semibold text-slate-200 hover:bg-slate-800 lg:hidden">
            {menuOpen ? <X aria-hidden className="size-4" /> : <Menu aria-hidden className="size-4" />}
            <span className="hidden sm:inline">Menu</span>
          </button>
        </div>
      </header>
      <div className="flex min-w-0 flex-1 flex-col lg:flex-row">
        <div id="vehicsim-navigation"
          className={`${menuOpen ? "block" : "hidden"} shrink-0 border-b border-slate-800 bg-[#0f141c] text-white transition-[width] lg:block ${collapsed ? "lg:w-[72px]" : "lg:w-[272px]"} lg:border-r lg:border-slate-800 lg:border-b-0 print:hidden`}
          onKeyDown={onMenuKeyDown}
          onClick={(event) => {
            if (menuOpen && (event.target as Element).closest("a")) setOpenMenuPath(null);
          }}
        >
          <VehicSimSidebar />
        </div>
        <ProjectGate>{children}</ProjectGate>
      </div>
    </div>
  );
}
