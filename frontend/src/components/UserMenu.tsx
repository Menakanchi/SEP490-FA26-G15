"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Languages, LogOut, Moon, Sun, UserRound } from "lucide-react";
import { usePreferences, useT, type Lang, type Theme } from "@/components/Preferences";
import { useAuth } from "@/context/AuthContext";
import { initials, ROLE_LABELS } from "@/components/VehicSimUi";

/** Ảnh đại diện trên thanh trên cùng: bấm mở menu Hồ sơ / Đăng xuất (thay nút Đăng xuất ở cuối sidebar). */
export function UserMenu() {
  const router = useRouter();
  const { user, role, logout } = useAuth();
  const [open, setOpen] = useState(false);
  const { lang, theme, setLang, setTheme } = usePreferences();
  const t = useT();
  const [loggingOut, setLoggingOut] = useState(false);
  const [error, setError] = useState("");
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const name = user?.full_name || user?.name || user?.email || "Tài khoản";
  const roleLabel = t(ROLE_LABELS[role ?? ""] ?? "");

  useEffect(() => {
    if (!open) return;
    const onPointer = (event: PointerEvent) => {
      if (root.current && !root.current.contains(event.target as Node)) setOpen(false);
    };
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") { setOpen(false); button.current?.focus(); }
    };
    document.addEventListener("pointerdown", onPointer);
    document.addEventListener("keydown", onKey);
    return () => { document.removeEventListener("pointerdown", onPointer); document.removeEventListener("keydown", onKey); };
  }, [open]);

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
        ref={button}
        type="button"
        aria-label={t("Tài khoản")}
        aria-haspopup="menu"
        aria-expanded={open}
        title={roleLabel ? `${name} · ${roleLabel}` : name}
        onClick={() => setOpen((v) => !v)}
        className="flex min-h-10 min-w-10 items-center justify-center rounded-lg px-1.5 text-white transition-colors hover:bg-white/10"
      >
        {user?.avatar_url ? (
          // eslint-disable-next-line @next/next/no-img-element -- ảnh đại diện người dùng
          <img src={user.avatar_url} alt="" className="size-8 shrink-0 rounded-full object-cover ring-1 ring-white/30" />
        ) : (
          <span aria-hidden className="grid size-8 shrink-0 place-items-center rounded-full bg-emerald-500/20 text-[12px] font-bold text-emerald-400 ring-1 ring-emerald-400/40">{initials(name)}</span>
        )}
      </button>
      {open && (
        <div role="menu" aria-label={t("Tài khoản")} className="absolute right-0 top-full z-50 mt-2 w-72 overflow-hidden rounded-xl border border-vehicsim-line bg-vehicsim-surface text-vehicsim-ink shadow-xl">
          <div className="border-b border-vehicsim-line px-4 py-3">
            <p className="truncate text-[14px] font-bold">{name}</p>
            {user?.email && <p className="truncate text-[12px] text-vehicsim-muted">{user.email}</p>}
            {roleLabel && <p className="mt-0.5 text-[12px] font-semibold text-vehicsim-primary">{roleLabel}</p>}
          </div>
          <div className="p-1.5">
            <Link
              href="/profile"
              role="menuitem"
              aria-label={t("Hồ sơ cá nhân")}
              onClick={() => setOpen(false)}
              className="flex min-h-10 items-center gap-2.5 rounded-lg px-3 text-[14px] font-semibold hover:bg-vehicsim-soft"
            >
              <UserRound aria-hidden className="size-4" />{t("Hồ sơ cá nhân")}
            </Link>
            <PreferenceRow
              icon={<Languages aria-hidden className="size-4" />}
              label={t("Ngôn ngữ")}
              value={lang}
              options={[["vi", "Tiếng Việt"], ["en", "English"]] as [Lang, string][]}
              onChange={setLang}
            />
            <PreferenceRow
              icon={theme === "dark" ? <Moon aria-hidden className="size-4" /> : <Sun aria-hidden className="size-4" />}
              label={t("Giao diện")}
              value={theme}
              options={[["light", t("Sáng")], ["dark", t("Tối")]] as [Theme, string][]}
              onChange={setTheme}
            />
            <button
              type="button"
              role="menuitem"
              disabled={loggingOut}
              onClick={() => void signOut()}
              className="flex min-h-10 w-full items-center gap-2.5 rounded-lg px-3 text-left text-[14px] font-semibold text-vehicsim-danger hover:bg-vehicsim-danger-bg disabled:opacity-50"
            >
              <LogOut aria-hidden className="size-4" />{loggingOut ? t("Đang đăng xuất…") : t("Đăng xuất")}
            </button>
            {error && <p role="alert" className="px-3 py-1 text-[12px] text-vehicsim-danger">{error}</p>}
          </div>
        </div>
      )}
    </div>
  );
}

/** Một dòng trong menu: nhãn bên trái, nhóm nút chọn bên phải (đang chọn thì tô màu). */
function PreferenceRow<T extends string>({ icon, label, value, options, onChange }: {
  icon: React.ReactNode; label: string; value: T; options: [T, string][]; onChange: (value: T) => void;
}) {
  return (
    <div role="group" aria-label={label} className="flex min-h-10 items-center justify-between gap-2 rounded-lg px-3 text-[14px] font-semibold">
      <span className="flex items-center gap-2.5">{icon}{label}</span>
      <span className="flex rounded-lg border border-vehicsim-line p-0.5">
        {options.map(([key, text]) => (
          <button
            key={key}
            type="button"
            role="menuitemradio"
            aria-checked={value === key}
            onClick={() => onChange(key)}
            className={value === key
              ? "whitespace-nowrap rounded-md bg-vehicsim-primary px-2 py-0.5 text-[12px] font-bold text-white"
              : "whitespace-nowrap rounded-md px-2 py-0.5 text-[12px] font-semibold text-vehicsim-muted hover:bg-vehicsim-soft"}
          >
            {text}
          </button>
        ))}
      </span>
    </div>
  );
}
