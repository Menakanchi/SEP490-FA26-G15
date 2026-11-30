"use client";

import React, { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import { cx, fmt, initials } from "@/components/VehicSimUi";
import { useAuth } from "@/context/AuthContext";
import { ApiError } from "@/services/api";
import { vehicsimApi } from "@/services/vehicsim";
import type { WorkspaceChatMessage } from "@/types/vehicsim";

/** Mã ngẫu nhiên 32 ký tự hex cho một lần soạn tin; `randomUUID` chỉ có ở ngữ cảnh an toàn nên có đường dự phòng. */
export function newClientMessageId(): string {
  const c = globalThis.crypto;
  if (typeof c?.randomUUID === "function") return c.randomUUID();
  const bytes = new Uint8Array(16);
  if (c?.getRandomValues) c.getRandomValues(bytes);
  else for (let i = 0; i < bytes.length; i++) bytes[i] = Math.floor(Math.random() * 256);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

/** Số tin mỗi lần tải (lần mở và mỗi lần bấm "Xem tin cũ hơn"). */
const CHAT_PAGE = 50;
/** Số tin tối đa của một lần tải bù khi nối lại kênh (bằng trần của API); đủ 200 thì tải tiếp trang kế. */
const CATCH_UP_PAGE = 200;
/** Kênh sống lâu hơn mức này rồi mới đóng = server đóng do hết hạn (10 phút), không phải lỗi: nối lại ngay. */
const NORMAL_STREAM_MS = 5000;
/** Chờ trước khi nối lại kênh realtime sau lỗi: 1 s, 2 s, 4 s… tối đa 30 s. */
const reconnectDelay = (attempt: number) => Math.min(30_000, 1000 * 2 ** attempt);

type ChatLink = "connecting" | "live" | "offline";
const CHAT_LINK: Record<ChatLink, { label: string; dot: string }> = {
  connecting: { label: "Đang kết nối…", dot: "bg-vehicsim-warn" },
  live: { label: "Trực tiếp", dot: "bg-vehicsim-ok" },
  offline: { label: "Mất kết nối", dot: "bg-vehicsim-danger" },
};

/** Ghép tin mới vào cuối, bỏ tin đã có (tin vừa gửi có thể về lại qua kênh realtime). */
function appendMessages(prev: WorkspaceChatMessage[], incoming: WorkspaceChatMessage[]): WorkspaceChatMessage[] {
  if (incoming.length === 0) return prev;
  const seen = new Set(prev.map((m) => m.id));
  const fresh = incoming.filter((m) => !seen.has(m.id));
  return fresh.length ? [...prev, ...fresh].sort((a, b) => a.id - b.id) : prev;
}

/**
 * Kênh trao đổi của một workspace (Manager và thành viên): tải 50 tin gần nhất, nhận tin mới qua SSE (nối lại và tải bù tin
 * bị lỡ khi đứt), tải tin cũ hơn, gửi tin. {@code writable} = workspace đang hoạt động; lưu trữ thì chỉ đọc.
 * {@code onAccessLost}: người dùng không còn thuộc workspace (kênh hoặc gửi tin trả 403/404); panel giữ thông báo và nút "Chọn workspace khác"
 * gọi hàm này để nơi gọi tải lại danh sách (không tự chuyển workspace khi người dùng chưa biết mình bị bớt).
 */
export function WorkspaceChatPanel({ workspaceId, writable = true, className, onAccessLost }: {
  workspaceId: number; writable?: boolean; className?: string; onAccessLost?: () => void;
}) {
  const { user } = useAuth();
  const [messages, setMessages] = useState<WorkspaceChatMessage[]>([]);
  const [loaded, setLoaded] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [text, setText] = useState("");
  const [sending, setSending] = useState(false);
  const [link, setLink] = useState<ChatLink>("connecting");
  const [accessLost, setAccessLost] = useState(false);
  const onAccessLostRef = useRef(onAccessLost);
  const [hasOlder, setHasOlder] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const boxRef = useRef<HTMLDivElement>(null);
  const draftRef = useRef<{ id: string; text: string; workspaceId: number } | null>(null);
  const lastMessageId = messages.length ? messages[messages.length - 1].id : undefined;
  const lastMessageRef = useRef<number | undefined>(undefined);
  /** Vị trí cuộn trước khi chèn tin cũ lên đầu, để khung chat không nhảy. */
  const keepScrollRef = useRef<{ height: number; top: number } | null>(null);
  /** Người dùng đang ở cuối khung chat (tin mới thì cuộn theo); đang đọc tin cũ thì không kéo xuống. */
  const atBottomRef = useRef(true);
  const lastIsMine = messages.length > 0 && String(messages[messages.length - 1].sender.id) === String(user?.id);

  useEffect(() => {
    lastMessageRef.current = lastMessageId;
  }, [lastMessageId]);

  useEffect(() => {
    onAccessLostRef.current = onAccessLost;
  }, [onAccessLost]);

  /** Không còn thuộc workspace: bỏ lịch sử đã tải và ô nhập (không cho người đã bị bớt đọc tiếp tin cũ trên màn hình). */
  const loseAccess = useCallback(() => {
    setAccessLost(true);
    setMessages([]);
    setHasOlder(false);
    setError(null);
  }, []);

  useEffect(() => {
    let active = true;
    vehicsimApi.workspaceMessages(workspaceId, CHAT_PAGE)
      .then((msgs) => { if (!active) return; setMessages(msgs); setHasOlder(msgs.length >= CHAT_PAGE); setLoaded(true); })
      .catch((err) => { if (active) { setError(err instanceof Error ? err.message : "Không tải được tin nhắn"); setLoaded(true); } });
    return () => { active = false; };
  }, [workspaceId]);

  // Chat realtime (SSE): mỗi lần nối (kể cả nối lại sau khi kênh hết hạn / mạng rớt) tải bù các tin gửi sau tin cuối đang có.
  // 401/403/404 = không còn quyền: dừng hẳn.
  useEffect(() => {
    if (!loaded) return;
    const ctrl = new AbortController();
    const wait = (ms: number) =>
      new Promise<void>((resolve) => {
        const timer = window.setTimeout(resolve, ms);
        ctrl.signal.addEventListener("abort", () => { window.clearTimeout(timer); resolve(); });
      });
    // Tải bù theo trang 200 tin cho đến khi hết, để người vắng lâu không bị hở khoảng giữa tin đã có và tin trực tiếp.
    const catchUp = async () => {
      let after = lastMessageRef.current;
      for (;;) {
        const missed = await vehicsimApi.workspaceMessages(workspaceId, CATCH_UP_PAGE, after);
        if (ctrl.signal.aborted) return;
        setMessages((prev) => appendMessages(prev, missed));
        if (missed.length < CATCH_UP_PAGE) return;
        after = missed[missed.length - 1].id;
      }
    };
    const run = async () => {
      let attempt = 0;
      while (!ctrl.signal.aborted) {
        const openedAt = Date.now();
        try {
          await vehicsimApi.streamWorkspaceMessages(
            workspaceId,
            {
              onReady: () => {
                attempt = 0;
                setLink("live");
                void catchUp().catch(() => undefined);
              },
              onMessage: (m) => setMessages((prev) => appendMessages(prev, [m])),
            },
            ctrl.signal,
          );
          if (Date.now() - openedAt >= NORMAL_STREAM_MS) { attempt = 0; continue; }
        } catch (err) {
          if (ctrl.signal.aborted) return;
          if (err instanceof ApiError && [401, 403, 404].includes(err.status)) {
            setLink("offline");
            if (err.status !== 401) loseAccess();   // 401 = phiên hết hạn, đã có xử lý toàn cục
            return;
          }
        }
        if (ctrl.signal.aborted) return;
        setLink(attempt > 2 ? "offline" : "connecting");
        await wait(reconnectDelay(attempt++));
      }
    };
    void run();
    return () => ctrl.abort();
  }, [loaded, workspaceId, loseAccess]);

  useEffect(() => {
    const box = boxRef.current;
    if (box && (atBottomRef.current || lastIsMine)) box.scrollTop = box.scrollHeight;
  }, [lastMessageId, lastIsMine]);

  useLayoutEffect(() => {
    const box = boxRef.current;
    const keep = keepScrollRef.current;
    if (box && keep) { box.scrollTop = box.scrollHeight - keep.height + keep.top; keepScrollRef.current = null; }
  }, [messages]);

  const loadOlder = async () => {
    const first = messages[0];
    if (!first || loadingOlder) return;
    setLoadingOlder(true);
    try {
      const older = await vehicsimApi.workspaceMessages(workspaceId, CHAT_PAGE, undefined, first.id);
      const box = boxRef.current;
      if (box) keepScrollRef.current = { height: box.scrollHeight, top: box.scrollTop };
      setMessages((prev) => appendMessages(prev, older));
      setHasOlder(older.length >= CHAT_PAGE);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không tải được tin nhắn cũ");
    } finally {
      setLoadingOlder(false);
    }
  };

  const send = async (e: React.FormEvent) => {
    e.preventDefault();
    const body = text.trim();
    if (!body || sending) return;
    setSending(true);
    setError(null);
    // Mã chống gửi trùng gắn với nội dung đang soạn: gửi lại sau khi mất phản hồi dùng đúng mã cũ, sửa nội dung thì lấy mã mới.
    if (draftRef.current?.text !== body || draftRef.current.workspaceId !== workspaceId) {
      draftRef.current = { id: newClientMessageId(), text: body, workspaceId };
    }
    try {
      const sent = await vehicsimApi.sendWorkspaceMessage(workspaceId, { message: body, client_message_id: draftRef.current.id });
      draftRef.current = null;
      setMessages((prev) => appendMessages(prev, [sent]));
      setText("");
    } catch (err) {
      if (err instanceof ApiError && (err.status === 403 || err.status === 404)) loseAccess();
      else setError(err instanceof Error ? err.message : "Không gửi được tin nhắn");
    } finally {
      setSending(false);
    }
  };

  return (
    <div className={cx("flex min-h-0 flex-col", className)}>
      <div className="flex items-center justify-between gap-2 px-1 pb-2 text-[12px] text-vehicsim-faint">
        <span className="flex items-center gap-[6px]" role="status" aria-label={`Kênh chat: ${CHAT_LINK[link].label}`}>
          <span className={cx("inline-block h-2 w-2 rounded-full", CHAT_LINK[link].dot)} />
          {CHAT_LINK[link].label}
        </span>
        <span>{messages.length} trao đổi</span>
      </div>
      <div
        ref={boxRef}
        aria-live="polite"
        onScroll={(e) => {
          const box = e.currentTarget;
          atBottomRef.current = box.scrollHeight - box.scrollTop - box.clientHeight < 80;
        }}
        className="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto rounded-xl bg-vehicsim-soft p-3"
      >
        {hasOlder ? (
          <button type="button" onClick={loadOlder} disabled={loadingOlder}
            className="self-center rounded-full border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-[6px] text-[12px] font-semibold text-vehicsim-ink hover:bg-vehicsim-soft disabled:opacity-50">
            {loadingOlder ? "Đang tải…" : "Xem tin cũ hơn"}
          </button>
        ) : (
          messages.length >= CHAT_PAGE && <p className="self-center text-[12px] text-vehicsim-faint">Đầu cuộc trò chuyện</p>
        )}
        {!loaded && <p role="status" className="py-6 text-center text-[13px] text-vehicsim-faint">Đang tải tin nhắn…</p>}
        {loaded && !accessLost && messages.length === 0 && (
          <p className="py-6 text-center text-[13px] text-vehicsim-faint">Chưa có tin nhắn nào. Gửi tin đầu tiên để trao đổi với team.</p>
        )}
        {messages.map((msg) => {
          const isMe = String(msg.sender.id) === String(user?.id);
          const avatar = isMe ? user?.avatar_url : (typeof window !== "undefined" ? localStorage.getItem(`vehicsim_avatar_${msg.sender.id}`) || undefined : undefined);
          return (
            <div key={msg.id} className={cx("flex max-w-[88%] gap-2", isMe ? "flex-row-reverse self-end" : "flex-row self-start")}>
              {avatar ? (
                // eslint-disable-next-line @next/next/no-img-element -- ảnh đại diện người chat
                <img src={avatar} alt="" className="mt-0.5 size-7 shrink-0 rounded-full object-cover ring-1 ring-vehicsim-line-strong" />
              ) : (
                <span aria-hidden className="mt-0.5 grid size-7 shrink-0 place-items-center rounded-full bg-vehicsim-primary-bg text-[10px] font-bold text-vehicsim-primary">{initials(msg.sender.full_name)}</span>
              )}
              <div className={cx("flex flex-col rounded-[12px] px-3 py-2", isMe ? "bg-vehicsim-primary text-white" : "border border-vehicsim-line bg-vehicsim-surface text-vehicsim-ink")}>
                <div className={cx("mb-0.5 flex items-center gap-1.5 text-[11px]", isMe ? "text-white/75" : "text-vehicsim-muted")}>
                  {!isMe && <span className="font-bold text-vehicsim-ink">{msg.sender.full_name}</span>}
                  <span>{fmt.date(msg.created_date)}</span>
                </div>
                <p className="whitespace-pre-wrap text-[13px] leading-relaxed">{msg.message_text}</p>
              </div>
            </div>
          );
        })}
      </div>
      {accessLost && (
        <div role="alert" className="flex flex-col items-start gap-2 pt-2 text-[13px] text-vehicsim-danger">
          <p>Bạn không còn thuộc workspace này nên không xem hoặc gửi tin được. Liên hệ Manager nếu đây là nhầm lẫn.</p>
          {onAccessLost && (
            <button type="button" onClick={() => onAccessLostRef.current?.()}
              className="rounded-full border border-vehicsim-line px-3 py-[6px] text-[12px] font-semibold text-vehicsim-ink hover:bg-vehicsim-soft">
              Chọn workspace khác
            </button>
          )}
        </div>
      )}
      {error && <p role="alert" className="pt-2 text-[12px] text-vehicsim-danger">{error}</p>}
      {accessLost ? null : writable ? (
        <form onSubmit={send} className="flex items-center gap-2 pt-3">
          <input
            value={text}
            onChange={(e) => setText(e.target.value)}
            maxLength={2000}
            aria-label="Nội dung tin nhắn"
            placeholder="Nhập tin nhắn…"
            className="min-w-0 flex-1 rounded-full border border-vehicsim-line bg-vehicsim-surface px-4 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
          />
          <button type="submit" disabled={sending || !text.trim()}
            className="rounded-full bg-vehicsim-primary px-4 py-2 text-[13px] font-semibold text-white hover:bg-vehicsim-primary-hover disabled:opacity-50">
            {sending ? "…" : "Gửi"}
          </button>
        </form>
      ) : (
        <p className="pt-3 text-center text-[12px] text-vehicsim-faint">Workspace đã lưu trữ — chỉ xem tin nhắn.</p>
      )}
    </div>
  );
}
