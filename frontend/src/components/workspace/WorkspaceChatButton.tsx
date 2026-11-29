"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { MessageCircle, X } from "lucide-react";
import { useAuth } from "@/context/AuthContext";
import { useDismiss } from "@/components/project/ProjectUi";
import { WORKSPACE_ROLES } from "@/components/workspaceAccess";
import { WorkspaceChatPanel } from "@/components/workspace/WorkspaceChatPanel";
import { ApiError } from "@/services/api";
import { vehicsimApi } from "@/services/vehicsim";
import type { WorkspaceChatMessage, WorkspaceSummary } from "@/types/vehicsim";

const LAST_KEY = "vehicsim.chat.workspace";
/** Sự kiện để trang khác (vd. trang workspace) mở ô chat của một workspace: `detail` = id workspace. */
export const OPEN_WORKSPACE_CHAT = "vehicsim-open-workspace-chat";

export function openWorkspaceChat(workspaceId: number) {
  window.dispatchEvent(new CustomEvent(OPEN_WORKSPACE_CHAT, { detail: workspaceId }));
}

/** Số workspace tối đa được nghe tin mới chạy nền (mỗi workspace một kết nối SSE). */
const WATCH_MAX = 5;
const seenKey = (userId: string | number, workspaceId: number) => `vehicsim.chat.seen.${userId}.${workspaceId}`;

/** Id tin cuối người này đã xem trong workspace; null = chưa từng ghi (lần đầu dùng: không báo tin cũ là chưa đọc). */
function readSeen(userId: string | number, workspaceId: number): number | null {
  try {
    const raw = window.localStorage.getItem(seenKey(userId, workspaceId));
    return raw === null ? null : Number(raw) || 0;
  } catch {
    return 0;
  }
}

function writeSeen(userId: string | number, workspaceId: number, messageId: number) {
  try {
    if ((readSeen(userId, workspaceId) ?? 0) < messageId) window.localStorage.setItem(seenKey(userId, workspaceId), String(messageId));
  } catch {
    // Không ghi được: chỉ không nhớ trạng thái đã đọc.
  }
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
  const [unread, setUnread] = useState<Record<number, boolean>>({});
  const root = useRef<HTMLDivElement>(null);
  const close = useCallback(() => setOpen(false), []);
  useDismiss(root, open, close);
  /** Id tin mới nhất đã biết của từng workspace (từ lần tải đầu và kênh chạy nền). */
  const latestRef = useRef<Record<number, number>>({});
  /** Workspace đang mở trong ô chat (null = ô chat đóng): tin tới đây coi như đã đọc. */
  const viewingRef = useRef<number | null>(null);
  const me = user?.id;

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

  // Tải danh sách workspace ngay khi vào app để nghe tin mới chạy nền (chấm đỏ trên icon), không chỉ khi mở ô chat.
  useEffect(() => {
    if (allowed && workspaces === null) loadWorkspaces();
  }, [allowed, workspaces, loadWorkspaces]);

  // Đang xem workspace nào trong ô chat thì đánh dấu đã đọc tới tin mới nhất của workspace đó.
  const viewing = open ? selected : null;
  useEffect(() => {
    viewingRef.current = viewing;
    if (viewing === null || me === undefined) return;
    const latest = latestRef.current[viewing];
    if (latest) writeSeen(me, viewing, latest);
  }, [viewing, me]);

  /** Mở / chọn một workspace trong ô chat: tắt chấm đỏ của workspace đó (gọi từ thao tác người dùng, không trong effect). */
  const markRead = useCallback((workspaceId: number | null) => {
    if (workspaceId === null) return;
    setUnread((u) => (u[workspaceId] ? { ...u, [workspaceId]: false } : u));
  }, []);

  // Nghe tin mới chạy nền cho tối đa WATCH_MAX workspace đang hoạt động: tin của người khác khi ô chat đóng (hoặc đang xem
  // workspace khác) bật chấm đỏ. Nối lại có giãn cách như kênh chat; 401/403/404 thì dừng workspace đó.
  const watchIds = (workspaces ?? []).filter((w) => w.status === "ACTIVE").slice(0, WATCH_MAX).map((w) => w.id).join(",");
  useEffect(() => {
    if (!watchIds || me === undefined) return;
    const ctrl = new AbortController();
    const handle = (workspaceId: number, msg: WorkspaceChatMessage, initial = false) => {
      latestRef.current[workspaceId] = Math.max(latestRef.current[workspaceId] ?? 0, msg.id);
      const seen = readSeen(me, workspaceId);
      if (String(msg.sender.id) === String(me) || viewingRef.current === workspaceId || (initial && seen === null)) {
        writeSeen(me, workspaceId, msg.id);
        return;
      }
      if (msg.id > (seen ?? 0)) setUnread((u) => (u[workspaceId] ? u : { ...u, [workspaceId]: true }));
    };
    const wait = (ms: number) => new Promise<void>((resolve) => {
      const timer = window.setTimeout(resolve, ms);
      ctrl.signal.addEventListener("abort", () => { window.clearTimeout(timer); resolve(); });
    });
    const watch = async (workspaceId: number) => {
      try {
        const last = await vehicsimApi.workspaceMessages(workspaceId, 1);
        if (last.length) handle(workspaceId, last[last.length - 1], true);
      } catch {
        // Không đọc được tin cuối: vẫn thử nghe tin mới.
      }
      let attempt = 0;
      while (!ctrl.signal.aborted) {
        const openedAt = Date.now();
        try {
          await vehicsimApi.streamWorkspaceMessages(workspaceId, {
            onReady: () => {
              attempt = 0;
              const after = latestRef.current[workspaceId];
              if (after) vehicsimApi.workspaceMessages(workspaceId, 200, after).then((missed) => missed.forEach((m) => handle(workspaceId, m))).catch(() => undefined);
            },
            onMessage: (m) => handle(workspaceId, m),
          }, ctrl.signal);
          if (Date.now() - openedAt >= 5000) { attempt = 0; continue; }
        } catch (err) {
          if (ctrl.signal.aborted) return;
          if (err instanceof ApiError && [401, 403, 404].includes(err.status)) return;
        }
        await wait(Math.min(30_000, 1000 * 2 ** attempt++));
      }
    };
    watchIds.split(",").map(Number).forEach((id) => void watch(id));
    return () => ctrl.abort();
  }, [watchIds, me]);

  useEffect(() => {
    const onOpen = (event: Event) => {
      const id = Number((event as CustomEvent).detail);
      if (Number.isSafeInteger(id)) { setSelected(id); markRead(id); }
      setOpen(true);
    };
    window.addEventListener(OPEN_WORKSPACE_CHAT, onOpen);
    return () => window.removeEventListener(OPEN_WORKSPACE_CHAT, onOpen);
  }, [markRead]);

  useEffect(() => {
    if (selected === null) return;
    try { window.localStorage.setItem(LAST_KEY, String(selected)); } catch { /* chỉ không nhớ lựa chọn */ }
  }, [selected]);

  if (!allowed) return null;
  const current = workspaces?.find((w) => w.id === selected) ?? null;
  // Workspace đang mở trong ô chat không tính là chưa đọc.
  const unreadCount = Object.entries(unread).filter(([id, v]) => v && Number(id) !== viewing).length;

  return (
    <div ref={root} className="relative">
      <button
        type="button"
        onClick={() => { if (!open) markRead(selected); setOpen(!open); }}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={unreadCount ? `Trao đổi workspace: có tin mới ở ${unreadCount} workspace` : "Trao đổi workspace"}
        title={unreadCount ? "Trao đổi workspace — có tin mới" : "Trao đổi workspace"}
        className="relative grid size-10 place-items-center rounded-lg border border-slate-700 bg-slate-900 text-slate-200 transition-colors hover:bg-slate-800"
      >
        <MessageCircle aria-hidden className="size-[18px]" />
        {unreadCount > 0 && <span aria-hidden className="absolute -right-1 -top-1 size-3 rounded-full bg-rose-500 ring-2 ring-[#0f141c]" />}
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
                  onChange={(e) => { setSelected(Number(e.target.value)); markRead(Number(e.target.value)); }}
                  className="w-full truncate rounded-lg border border-vehicsim-line bg-vehicsim-surface px-2 py-1.5 text-[14px] font-bold"
                >
                  {workspaces.map((w) => <option key={w.id} value={w.id}>{unread[w.id] ? "● " : ""}{w.name}{w.status !== "ACTIVE" ? " (lưu trữ)" : ""}</option>)}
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
