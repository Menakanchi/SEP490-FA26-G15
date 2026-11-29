"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { MessageCircle, X } from "lucide-react";
import { useAuth } from "@/context/AuthContext";
import { useDismiss } from "@/components/project/ProjectUi";
import { WORKSPACE_ROLES } from "@/components/workspaceAccess";
import { WorkspaceChatPanel } from "@/components/workspace/WorkspaceChatPanel";
import { vehicsimApi } from "@/services/vehicsim";
import type { WorkspaceSummary } from "@/types/vehicsim";

const LAST_KEY = "vehicsim.chat.workspace";
/** Sự kiện để trang khác (vd. trang workspace) mở ô chat của một workspace: `detail` = id workspace. */
export const OPEN_WORKSPACE_CHAT = "vehicsim-open-workspace-chat";

export function openWorkspaceChat(workspaceId: number) {
  window.dispatchEvent(new CustomEvent(OPEN_WORKSPACE_CHAT, { detail: workspaceId }));
}

function readLast(): number | null {
  try {
    const v = Number(window.localStorage.getItem(LAST_KEY));
    return Number.isSafeInteger(v) && v > 0 ? v : null;
  } catch {
    return null;
  }
}

/** Icon chat trên header (Manager / Kỹ sư / Người duyệt): bấm mở ô chat workspace dạng popup, chọn được workspace nếu thuộc nhiều nơi. */
export function WorkspaceChatButton() {
  const { user } = useAuth();
  const allowed = WORKSPACE_ROLES.includes(user?.roleCode ?? "");
  const [open, setOpen] = useState(false);
  const [workspaces, setWorkspaces] = useState<WorkspaceSummary[] | null>(null);
  const [selected, setSelected] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const root = useRef<HTMLDivElement>(null);
  const close = useCallback(() => setOpen(false), []);
  useDismiss(root, open, close);

  const loadWorkspaces = useCallback(() => {
    vehicsimApi.myWorkspaces()
      .then((list) => {
        setWorkspaces(list);
        setSelected((cur) => {
          if (cur && list.some((w) => w.id === cur)) return cur;
          const last = readLast();
          return list.find((w) => w.id === last)?.id ?? list.find((w) => w.status === "ACTIVE")?.id ?? list[0]?.id ?? null;
        });
      })
      .catch((err) => setError(err instanceof Error ? err.message : "Không tải được workspace"));
  }, []);

  useEffect(() => {
    if (open && workspaces === null) loadWorkspaces();
  }, [open, workspaces, loadWorkspaces]);

  useEffect(() => {
    const onOpen = (event: Event) => {
      const id = Number((event as CustomEvent).detail);
      if (Number.isSafeInteger(id)) setSelected(id);
      setOpen(true);
    };
    window.addEventListener(OPEN_WORKSPACE_CHAT, onOpen);
    return () => window.removeEventListener(OPEN_WORKSPACE_CHAT, onOpen);
  }, []);

  useEffect(() => {
    if (selected === null) return;
    try { window.localStorage.setItem(LAST_KEY, String(selected)); } catch { /* chỉ không nhớ lựa chọn */ }
  }, [selected]);

  if (!allowed) return null;
  const current = workspaces?.find((w) => w.id === selected) ?? null;

  return (
    <div ref={root} className="relative">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label="Trao đổi workspace"
        title="Trao đổi workspace"
        className="relative grid size-10 place-items-center rounded-lg border border-slate-700 bg-slate-900 text-slate-200 transition-colors hover:bg-slate-800"
      >
        <MessageCircle aria-hidden className="size-[18px]" />
      </button>
      {open && (
        <div
          role="dialog"
          aria-label="Trao đổi workspace"
          className="fixed inset-x-2 top-[64px] z-50 flex h-[min(560px,calc(100dvh-80px))] flex-col rounded-2xl border border-vehicsim-line bg-vehicsim-surface p-4 text-vehicsim-ink shadow-2xl sm:absolute sm:inset-x-auto sm:right-0 sm:top-[calc(100%+8px)] sm:w-[380px]"
        >
          <div className="flex items-center gap-2 pb-3">
            <MessageCircle aria-hidden className="size-5 shrink-0 text-vehicsim-primary" />
            <span className="min-w-0 flex-1">
              {workspaces && workspaces.length > 1 ? (
                <select
                  aria-label="Chọn workspace"
                  value={selected ?? ""}
                  onChange={(e) => setSelected(Number(e.target.value))}
                  className="w-full truncate rounded-lg border border-vehicsim-line bg-vehicsim-surface px-2 py-1.5 text-[14px] font-bold"
                >
                  {workspaces.map((w) => <option key={w.id} value={w.id}>{w.name}{w.status !== "ACTIVE" ? " (lưu trữ)" : ""}</option>)}
                </select>
              ) : (
                <span className="block truncate text-[15px] font-bold">{current?.name ?? "Trao đổi workspace"}</span>
              )}
            </span>
            {current && <Link href={`/workspace/${current.id}`} onClick={close} className="shrink-0 text-[12px] font-semibold text-vehicsim-decision hover:underline">Mở workspace</Link>}
            <button type="button" onClick={close} aria-label="Đóng ô chat" className="grid size-8 shrink-0 place-items-center rounded-lg text-vehicsim-muted hover:bg-vehicsim-soft">
              <X aria-hidden className="size-4" />
            </button>
          </div>
          {error && <p role="alert" className="text-[13px] text-vehicsim-danger">{error}</p>}
          {workspaces === null && !error && <p role="status" className="text-[13px] text-vehicsim-muted">Đang tải workspace…</p>}
          {workspaces && workspaces.length === 0 && (
            <p className="py-8 text-center text-[13px] text-vehicsim-muted">Bạn chưa thuộc workspace nào để trao đổi.</p>
          )}
          {current && <WorkspaceChatPanel key={current.id} workspaceId={current.id} writable={current.status === "ACTIVE"} className="flex-1" />}
        </div>
      )}
    </div>
  );
}
