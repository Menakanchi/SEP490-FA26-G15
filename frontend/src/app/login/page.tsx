"use client";

import React, { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { homeFor, useAuth } from "@/context/AuthContext";
import { AuthCard, inputClass, labelClass, linkClass, primaryButtonClass, secondaryButtonClass } from "@/components/auth/AuthCard";
import { FieldError, useFieldErrors } from "@/components/auth/useFieldErrors";
import { Lock, Mail, Loader2, ShieldCheck } from "lucide-react";
import { ApiError } from "@/services/api";

function MfaDialog({ loading, error, onCancel, onSubmit }: {
  loading: boolean;
  error: string | null;
  onCancel: () => void;
  onSubmit: (code: string) => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [code, setCode] = useState("");

  useEffect(() => {
    const element = dialog.current;
    element?.showModal();
    return () => { if (element?.open) element.close(); };
  }, []);

  return (
    <dialog ref={dialog} aria-labelledby="mfa-title" aria-describedby="mfa-help"
      onCancel={(event) => { event.preventDefault(); if (!loading) onCancel(); }}
      className="m-auto w-[calc(100%-2rem)] max-w-[440px] rounded-xl border border-vehicsim-line bg-vehicsim-surface p-6 text-vehicsim-ink shadow-xl backdrop:bg-black/50 sm:p-8">
      <div className="mb-4 flex size-11 items-center justify-center rounded-xl bg-vehicsim-primary-bg text-vehicsim-primary">
        <ShieldCheck className="size-5" aria-hidden="true" />
      </div>
      <h2 id="mfa-title" className="text-xl font-bold">Xác thực hai bước</h2>
      <p id="mfa-help" className="mt-2 text-sm leading-relaxed text-vehicsim-muted">
        Nhập mã 6 số từ ứng dụng xác thực hoặc dùng một mã khôi phục của bạn.
      </p>
      <form className="mt-5 flex flex-col gap-4" onSubmit={(event) => { event.preventDefault(); if (!loading && code.trim()) onSubmit(code.trim()); }}>
        <div>
          <label htmlFor="login-mfa" className={labelClass}>Mã xác thực hoặc mã khôi phục</label>
          <input id="login-mfa" type="text" autoComplete="one-time-code" autoFocus required maxLength={64}
            className={inputClass} value={code} onChange={(event) => setCode(event.target.value)} />
        </div>
        {error && <p role="alert" className="rounded-lg border border-vehicsim-danger/30 bg-vehicsim-danger-bg px-4 py-3 text-sm text-vehicsim-danger">{error}</p>}
        <button type="submit" disabled={loading || !code.trim()} className={primaryButtonClass}>
          {loading && <Loader2 className="size-4 animate-spin" />}
          {loading ? "Đang xác thực…" : "Xác nhận và đăng nhập"}
        </button>
        <button type="button" disabled={loading} onClick={onCancel} className="min-h-11 rounded-lg border border-vehicsim-line-strong text-sm font-semibold text-vehicsim-ink disabled:opacity-50">
          Quay lại
        </button>
      </form>
    </dialog>
  );
}

export default function LoginPage() {
  const { errors, invalid, clear } = useFieldErrors();
  const router = useRouter();
  const { login } = useAuth();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [showMfa, setShowMfa] = useState(false);
  const [mfaError, setMfaError] = useState<string | null>(null);
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const attemptLogin = async (mfaCode?: string) => {
    setLoading(true);
    setErrorMsg(null);
    setMfaError(null);
    try {
      const user = await login(email, password, mfaCode);
      router.push(user.mustChangePassword ? "/activate-account" : homeFor(user.role));
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : "Không thể đăng nhập. Vui lòng thử lại.";
      const needsMfa = err instanceof ApiError && err.status === 401 &&
        (err.code === "MFA_REQUIRED" || err.message === "Cần mã xác thực hoặc mã khôi phục hợp lệ.");
      if (needsMfa) {
        setShowMfa(true);
        if (mfaCode) setMfaError("Mã xác thực hoặc mã khôi phục không hợp lệ. Vui lòng thử lại.");
      } else if (mfaCode) {
        setMfaError(message);
      } else {
        setErrorMsg(message);
      }
    } finally {
      setLoading(false);
    }
  };

  return (
    <AuthCard
      title="Đăng nhập"
      subtitle="Tiếp tục vòng kiểm thử AEB / FCW của bạn trên VehicSim."
      error={errorMsg}
      footer={
        <>
          Chưa có tài khoản?{" "}
          <Link href="/register" className={linkClass}>
            Đăng ký bằng email
          </Link>
        </>
      }
    >
      <form onSubmit={(event) => { event.preventDefault(); if (!loading) void attemptLogin(); }} className="flex flex-col gap-4">
        <div>
          <label htmlFor="login-email" className={labelClass}>
            <Mail className="size-3.5" /> Email
          </label>
          <input
            id="login-email"
            onInvalid={invalid} aria-invalid={!!errors["login-email"]} aria-describedby={errors["login-email"] ? "login-email-error" : undefined}
            type="email"
            required
            autoComplete="email"
            className={inputClass}
            placeholder="ten@vidu.vn"
            value={email}
            onChange={(e) => { setEmail(e.target.value); clear("login-email"); }}
          />
          <FieldError id="login-email" message={errors["login-email"]} />
        </div>

        <div>
          <div className="flex items-center justify-between">
            <label htmlFor="login-password" className={labelClass}>
              <Lock className="size-3.5" /> Mật khẩu
            </label>
            <Link href="/forgot-password" className={`${linkClass} mb-[6px] text-[12px]`}>
              Quên mật khẩu?
            </Link>
          </div>
          <input
            id="login-password"
            onInvalid={invalid} aria-invalid={!!errors["login-password"]} aria-describedby={errors["login-password"] ? "login-password-error" : undefined}
            type={showPassword ? "text" : "password"}
            required
            autoComplete="current-password"
            className={inputClass}
            placeholder="••••••••"
            value={password}
            onChange={(e) => { setPassword(e.target.value); clear("login-password"); }}
          />
          <FieldError id="login-password" message={errors["login-password"]} />
          <button type="button" onClick={() => setShowPassword(!showPassword)} aria-pressed={showPassword} className={`mt-1 ${secondaryButtonClass}`}>{showPassword ? "Ẩn mật khẩu" : "Hiện mật khẩu"}</button>
        </div>

        <button type="submit" disabled={loading} className={primaryButtonClass}>
          {loading && <Loader2 className="size-4 animate-spin" />}
          {loading ? "Đang đăng nhập…" : "Đăng nhập"}
        </button>
      </form>
      {showMfa && <MfaDialog loading={loading} error={mfaError} onSubmit={(code) => void attemptLogin(code)} onCancel={() => { setShowMfa(false); setMfaError(null); }} />}
    </AuthCard>
  );
}
