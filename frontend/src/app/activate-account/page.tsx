"use client";

import React, { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { Loader2, Lock, Send } from "lucide-react";
import { AuthCard, inputClass, labelClass, primaryButtonClass, secondaryButtonClass } from "@/components/auth/AuthCard";
import { OtpCodeField } from "@/components/auth/OtpCodeField";
import { homeFor, useAuth } from "@/context/AuthContext";
import { requestAccountActivation } from "@/services/api";

export default function ActivateAccountPage() {
  const router = useRouter();
  const { user, isLoading, isAuthenticated, completeActivation, logout } = useAuth();
  const [requested, setRequested] = useState(false);
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    if (isLoading) return;
    if (!isAuthenticated) router.replace("/login");
    else if (user && !user.mustChangePassword) router.replace(homeFor(user.role));
  }, [isAuthenticated, isLoading, router, user]);

  const sendCode = async () => {
    const result = await requestAccountActivation();
    setNotice(result.message_vi);
  };

  const requestCode = async () => {
    setBusy(true); setError(null);
    try { await sendCode(); setRequested(true); }
    catch (e) { setError(e instanceof Error ? e.message : "Không thể yêu cầu mã xác minh."); }
    finally { setBusy(false); }
  };

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busy) return;
    setError(null);
    if (password.length < 8 || new TextEncoder().encode(password).length > 72) {
      setError("Mật khẩu mới cần ít nhất 8 ký tự và không quá 72 byte UTF-8."); return;
    }
    if (password !== confirm) { setError("Mật khẩu nhập lại không khớp."); return; }
    setBusy(true);
    try {
      const activeUser = await completeActivation(code, password);
      setPassword(""); setConfirm("");
      router.replace(homeFor(activeUser.role));
    } catch (e) { setError(e instanceof Error ? e.message : "Không thể kích hoạt tài khoản."); }
    finally { setBusy(false); }
  };

  if (isLoading || !isAuthenticated || !user?.mustChangePassword) {
    return <div role="status" className="flex min-h-dvh items-center justify-center"><Loader2 aria-label="Đang tải" className="size-6 animate-spin" /></div>;
  }

  return (
    <AuthCard title="Kích hoạt tài khoản VehicSim" subtitle="Để bảo vệ tài khoản, vui lòng xác minh email cá nhân và thiết lập mật khẩu mới." error={error} notice={notice}>
      {!requested ? (
        <button type="button" disabled={busy} onClick={() => void requestCode()} className={primaryButtonClass}>
          {busy ? <Loader2 className="size-4 animate-spin" /> : <Send className="size-4" />} Gửi mã xác minh
        </button>
      ) : (
        <form onSubmit={(event) => void submit(event)} className="space-y-4">
          <OtpCodeField email="email cá nhân đã đăng ký" value={code} onChange={setCode} onResend={sendCode} conditionalDelivery />
          <div>
            <label htmlFor="activation-password" className={labelClass}><Lock className="size-3.5" /> Mật khẩu mới</label>
            <input id="activation-password" type={showPassword ? "text" : "password"} autoComplete="new-password" required minLength={8} value={password} onChange={(e) => setPassword(e.target.value)} className={inputClass} />
            <p className="mt-1 text-xs text-vehicsim-muted">Tối thiểu 8 ký tự, tối đa 72 byte; khác mật khẩu ban đầu.</p>
          </div>
          <div>
            <label htmlFor="activation-confirm" className={labelClass}><Lock className="size-3.5" /> Nhập lại mật khẩu mới</label>
            <input id="activation-confirm" type={showPassword ? "text" : "password"} autoComplete="new-password" required value={confirm} onChange={(e) => setConfirm(e.target.value)} className={inputClass} />
            <button type="button" aria-pressed={showPassword} onClick={() => setShowPassword(!showPassword)} className={`mt-1 ${secondaryButtonClass}`}>{showPassword ? "Ẩn mật khẩu" : "Hiện mật khẩu"}</button>
          </div>
          <button type="submit" disabled={busy || code.length !== 6} className={primaryButtonClass}>{busy && <Loader2 className="size-4 animate-spin" />} {busy ? "Đang kích hoạt…" : "Xác nhận và kích hoạt"}</button>
        </form>
      )}
      <button type="button" disabled={busy} className={secondaryButtonClass} onClick={() => { void logout().then(() => router.replace("/login")).catch((e: unknown) => setError(e instanceof Error ? e.message : "Không thể đăng xuất.")); }}>Đăng xuất</button>
    </AuthCard>
  );
}
