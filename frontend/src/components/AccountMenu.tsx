"use client";

import React, { useEffect, useId, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { ChevronDown, Image as ImageIcon, KeyRound, Languages, LogOut, Moon, ShieldCheck, Sun, UserRound } from "lucide-react";
import { useAuth } from "@/context/AuthContext";
import { usePreferences, useT, type Lang, type Theme } from "@/components/Preferences";
import { ROLE_LABELS, cx, initials } from "@/components/VehicSimUi";
import { UserAvatar } from "@/components/UserAvatar";
import { createPortal } from "react-dom";
import { AccountDialog, type AccountDialogKind } from "@/components/account/AccountDialogs";

/**
 * Menu thả xuống ở góc phải trên cùng: mở trang hồ sơ, hoặc mở popup đổi ảnh / đổi mật khẩu / xác thực hai bước ngay tại trang đang xem, hoặc đăng xuất.
 * Đóng khi bấm ra ngoài, nhấn Esc hoặc chọn một mục.
 */
export function AccountMenu() {
  const router = useRouter();
  const { user, logout } = useAuth();
  const { lang, theme, setLang, setTheme } = usePreferences();
  const t = useT();
  const [open, setOpen] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);
  const [error, setError] = useState("");
  const [dialog, setDialog] = useState<AccountDialogKind | null>(null);
  const openDialog = (kind: AccountDialogKind) => { setOpen(false); setDialog(kind); };
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const menuId = useId();
  const name = user?.full_name || user?.name || "";
  const roleLabel = t(ROLE_LABELS[user?.roleCode ?? ""] ?? "");

  useEffect(() => {
    if (!open) return;
    const onPointer = (event: PointerEvent) => {
      if (root.current && !root.current.contains(event.target as Node)) setOpen(false);
    };
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") { setOpen(false); trigger.current?.focus(); }
    };
    document.addEventListener("pointerdown", onPointer);
    document.addEventListener("keydown", onKey);
    return () => { document.removeEventListener("pointerdown", onPointer); document.removeEventListener("keydown", onKey); };
  }, [open]);

  if (!user) return null;
  const fallback = (
    <span aria-hidden className="grid size-8 shrink-0 place-items-center rounded-full bg-emerald-500/20 text-[12px] font-bold text-emerald-400 ring-1 ring-emerald-400/40">{initials(name)}</span>
  );
  const itemClass = "flex min-h-10 w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-[13.5px] font-semibold text-vehicsim-ink transition-colors hover:bg-vehicsim-soft focus-visible:outline-2 focus-visible:outline-vehicsim-primary";

  const signOut = async () => {
    setLoggingOut(true);
    setError("");
    try {
      await logout();
      router.push("/login");
    } catch {
      setError(t("Không thể đăng xuất. Hãy kiểm tra kết nối và thử lại."));
    } finally {
      setLoggingOut(false);
    }
  };

  return (
    <div ref={root} className="relative">
      <button
        ref={trigger}
        type="button"
        aria-label={t("Tài khoản của tôi")}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        title={roleLabel ? `${name} · ${roleLabel}` : name}
        onClick={() => setOpen((value) => !value)}
        className="flex min-h-10 items-center gap-1 rounded-lg px-1.5 text-white transition-colors hover:bg-white/10 focus-visible:outline-2 focus-visible:outline-emerald-300"
      >
        <UserAvatar userId={user.id ?? ""} src={user.avatar_url} fallback={fallback} className="size-8 shrink-0 rounded-full object-cover ring-1 ring-white/30" />
        <ChevronDown aria-hidden className={cx("size-3.5 shrink-0 text-slate-300 transition-transform", open && "rotate-180")} />
      </button>

      {open && (
        <div id={menuId} role="menu" aria-label={t("Tài khoản")} className="absolute right-0 top-full z-50 mt-2 w-[min(320px,calc(100vw-1.5rem))] rounded-xl border border-vehicsim-line bg-vehicsim-surface p-2 text-vehicsim-ink shadow-xl">
          <Link href="/profile" role="menuitem" onClick={() => setOpen(false)} className="flex items-center gap-3 rounded-lg p-2 hover:bg-vehicsim-soft focus-visible:outline-2 focus-visible:outline-vehicsim-primary">
            <UserAvatar userId={user.id ?? ""} src={user.avatar_url} fallback={<span aria-hidden className="grid size-12 shrink-0 place-items-center rounded-full bg-vehicsim-primary-bg text-[15px] font-bold text-vehicsim-primary">{initials(name)}</span>} className="size-12 shrink-0 rounded-full object-cover ring-1 ring-vehicsim-line" />
            <span className="flex min-w-0 flex-col">
              <span className="truncate text-[14px] font-bold">{name}</span>
              <span className="truncate text-[12px] text-vehicsim-muted">{user.email}</span>
              {roleLabel && <span className="mt-0.5 text-[11.5px] font-semibold text-vehicsim-primary">{roleLabel}</span>}
            </span>
          </Link>
          <div role="separator" className="my-1.5 h-px bg-vehicsim-line" />
          <Link href="/profile" role="menuitem" onClick={() => setOpen(false)} className={itemClass}><UserRound aria-hidden className="size-4 text-vehicsim-primary" />{t("Hồ sơ cá nhân")}</Link>
          {/* Ba mục dưới mở popup riêng ngay tại trang đang xem, không chuyển sang trang hồ sơ. */}
          <button type="button" role="menuitem" aria-haspopup="dialog" onClick={() => openDialog("avatar")} className={itemClass}><ImageIcon aria-hidden className="size-4 text-vehicsim-primary" />{t("Đổi ảnh đại diện")}</button>
          <button type="button" role="menuitem" aria-haspopup="dialog" onClick={() => openDialog("password")} className={itemClass}><KeyRound aria-hidden className="size-4 text-vehicsim-primary" />{t("Đổi mật khẩu")}</button>
          <button type="button" role="menuitem" aria-haspopup="dialog" onClick={() => openDialog("mfa")} className={itemClass}><ShieldCheck aria-hidden className="size-4 text-vehicsim-primary" />{t("Xác thực hai bước")}</button>
          <div role="separator" className="my-1.5 h-px bg-vehicsim-line" />
          <PreferenceRow icon={<Languages aria-hidden className="size-4" />} label={t("Ngôn ngữ")} value={lang} options={[["vi", "Tiếng Việt"], ["en", "English"]] as [Lang, string][]} onChange={setLang} />
          <PreferenceRow icon={theme === "dark" ? <Moon aria-hidden className="size-4" /> : <Sun aria-hidden className="size-4" />} label={t("Giao diện")} value={theme} options={[["light", t("Sáng")], ["dark", t("Tối")]] as [Theme, string][]} onChange={setTheme} />
          <div role="separator" className="my-1.5 h-px bg-vehicsim-line" />
          <button type="button" role="menuitem" disabled={loggingOut} onClick={() => void signOut()} className={cx(itemClass, "text-vehicsim-danger hover:bg-vehicsim-danger-bg disabled:opacity-60")}>
            <LogOut aria-hidden className="size-4" />{loggingOut ? t("Đang đăng xuất…") : t("Đăng xuất")}
          </button>
          {error && <p role="alert" className="px-3 pb-1 pt-2 text-[12px] text-vehicsim-danger">{error}</p>}
        </div>
      )}
      {dialog && createPortal(<AccountDialog kind={dialog} onClose={() => { setDialog(null); trigger.current?.focus(); }} />, document.body)}
    </div>
  );
}

function PreferenceRow<T extends string>({ icon, label, value, options, onChange }: {
  icon: React.ReactNode; label: string; value: T; options: [T, string][]; onChange: (value: T) => void;
}) {
  return <div role="group" aria-label={label} className="flex min-h-10 items-center justify-between gap-2 px-3 text-[13px] font-semibold">
    <span className="flex items-center gap-2">{icon}{label}</span>
    <span className="flex rounded-lg border border-vehicsim-line p-0.5">
      {options.map(([key, text]) => <button key={key} type="button" role="menuitemradio" aria-checked={value === key} onClick={() => onChange(key)} className={cx("whitespace-nowrap rounded-md px-2 py-1 text-[12px]", value === key ? "bg-vehicsim-primary font-bold text-white" : "text-vehicsim-muted hover:bg-vehicsim-soft")}>{text}</button>)}
    </span>
  </div>;
}
