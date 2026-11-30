"use client";

import React, { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { homeFor, useAuth } from "@/context/AuthContext";
import { ApiError, requestRegisterCode } from "@/services/api";
import { FieldError, useFieldErrors } from "@/components/auth/useFieldErrors";
import { NAME_RULE, nameError } from "@/components/auth/nameRule";
import { AuthCard, inputClass, labelClass, linkClass, PasswordToggle, primaryButtonClass } from "@/components/auth/AuthCard";
import { OtpCodeField } from "@/components/auth/OtpCodeField";
import { Lock, Loader2, Mail, Send, User as UserIcon, UserPlus } from "lucide-react";

const MIN_PASSWORD_LENGTH = 8;

/**
 * Đăng ký 2 bước có xác minh email (TD-35): (1) email -> mã 6 số; (2) mã + họ tên + mật khẩu -> tài khoản EXPERIENCER và đăng nhập
 * luôn. Chỉ ai nhận được thư mới tạo được tài khoản; bước xin mã báo email đã đăng ký theo ADR-070.
 * Là luồng mặc định ở production (backend `REGISTRATION_MODE=auto`).
 */
export function OtpRegisterForm() {
  const { errors, invalid, clear, setField } = useFieldErrors();
  const router = useRouter();
  const { registerWithCode } = useAuth();

  const [step, setStep] = useState<"email" | "verify">("email");
  const [email, setEmail] = useState("");
  const [code, setCode] = useState("");
  const [codeError, setCodeError] = useState<string | null>(null);
  const [fullName, setFullName] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [password, setPassword] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const sendCode = async () => {
    setError(null);
    const res = await requestRegisterCode(email.trim());
    setNotice(res.message_vi);
  };

  const handleEmailSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    try {
      await sendCode();
      setStep("verify");
    } catch (err: unknown) {
      if (err instanceof ApiError && err.status === 409) setField("register-email", err.message);
      else setError(err instanceof Error ? err.message : "Không gửi được mã. Vui lòng thử lại.");
    } finally {
      setLoading(false);
    }
  };

  const handleVerifySubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldError(null);
    setCodeError(null);
    const names = fullName.trim().split(/\s+/);
    if (names.length < 2 || names.some((part) => !part)) {
      setFieldError("Vui lòng nhập đầy đủ họ và tên.");
      return;
    }
    if (nameError(fullName)) {
      setFieldError(NAME_RULE);
      return;
    }
    if (fullName.trim().length > 150) {
      setFieldError("Họ và tên tối đa 150 ký tự.");
      return;
    }
    if (names[0].length > 80 || names[names.length - 1].length > 80 || names.slice(1, -1).join(" ").length > 80) {
      setFieldError("Họ, tên đệm và tên cần có tối đa 80 ký tự mỗi phần.");
      return;
    }
    if (new TextEncoder().encode(password).length > 72) {
      setFieldError("Mật khẩu không được vượt quá 72 byte.");
      return;
    }
    setLoading(true);
    try {
      const user = await registerWithCode({ email: email.trim(), code, full_name: fullName, password });
      router.push(homeFor(user.role));
    } catch (err: unknown) {
      if (err instanceof ApiError && err.status === 400 && err.message.startsWith("Mã xác minh không đúng")) setCodeError(err.message);
      else setError(err instanceof Error ? err.message : "Đăng ký không thành công. Vui lòng thử lại.");
    } finally {
      setLoading(false);
    }
  };

  const footer = (
    <>
      Đã có tài khoản?{" "}
      <Link href="/login" className={linkClass}>
        Đăng nhập tại đây
      </Link>
    </>
  );

  if (step === "email") {
    return (
      <AuthCard
        stepLabel="Bước 1/2 · Email"
        title="Tạo tài khoản"
        subtitle="Nhập email để nhận mã xác minh 6 số. Chỉ người nhận được thư mới tạo được tài khoản."
        backHref="/login"
        backLabel="Quay lại trang Đăng nhập"
        error={error}
        footer={footer}
      >
        <form onSubmit={handleEmailSubmit} className="flex flex-col gap-4">
          <div>
            <label htmlFor="register-email" className={labelClass}>
              <Mail className="size-3.5" /> Email <span className="text-vehicsim-danger">*</span>
            </label>
            <input
              id="register-email"
              onInvalid={invalid} aria-invalid={!!errors["register-email"]}
              type="email"
              required
              maxLength={255}
              autoComplete="email"
              className={inputClass}
              placeholder="ten@vidu.vn"
              value={email}
              onChange={(e) => { setEmail(e.target.value); clear("register-email"); }}
              aria-describedby={errors["register-email"] ? "register-email-error" : undefined}
            />
            <FieldError id="register-email" message={errors["register-email"]} />
          </div>
          <button type="submit" disabled={loading} className={primaryButtonClass}>
            {loading ? <Loader2 className="size-4 animate-spin" /> : <Send className="size-4" />}
            <span>{loading ? "Đang gửi mã..." : "Gửi mã xác minh"}</span>
          </button>
        </form>
      </AuthCard>
    );
  }

  return (
    <AuthCard
      stepLabel="Bước 2/2 · Hoàn tất"
      title="Hoàn tất đăng ký"
      subtitle="Nhập mã trong email, họ tên và mật khẩu. Đăng ký xong bạn được đăng nhập luôn."
      backHref="/register"
      backLabel="Dùng email khác"
      onBack={() => {
        setStep("email");
        setCode("");
        setError(null);
        setNotice(null);
      }}
      error={error}
      notice={notice}
      footer={footer}
    >
      <form onSubmit={handleVerifySubmit} className="flex flex-col gap-4">
        <OtpCodeField email={email.trim()} value={code} onChange={value => { setCode(value); setCodeError(null); }} onResend={sendCode} error={codeError} />

        <div>
          <label htmlFor="register-name" className={labelClass}><UserIcon className="size-3.5" /> Họ và tên <span className="text-vehicsim-danger">*</span></label>
          <input id="register-name" onInvalid={invalid} aria-invalid={!!errors["register-name"] || !!(fieldError && !fieldError.startsWith("Mật khẩu"))} required autoComplete="name" className={inputClass} placeholder="Nguyễn Văn An" value={fullName} onChange={(e) => { setFullName(e.target.value); setFieldError(null); clear("register-name"); }} aria-describedby={(errors["register-name"] || (fieldError && !fieldError.startsWith("Mật khẩu"))) ? "register-name-error" : undefined} />
          <FieldError id="register-name" message={errors["register-name"] || (fieldError && !fieldError.startsWith("Mật khẩu") ? fieldError : null)} />
        </div>

        <div>
          <label htmlFor="register-password" className={labelClass}>
            <Lock className="size-3.5" /> Mật khẩu <span className="text-vehicsim-danger">*</span>
          </label>
          <div className="relative">
            <input
              id="register-password"
              onInvalid={invalid} aria-invalid={!!errors["register-password"] || !!fieldError?.startsWith("Mật khẩu")}
              type={showPassword ? "text" : "password"}
              required
              minLength={MIN_PASSWORD_LENGTH}
              maxLength={72}
              autoComplete="new-password"
              className={`${inputClass} pr-11`}
              placeholder={`Ít nhất ${MIN_PASSWORD_LENGTH} ký tự`}
              value={password}
              onChange={(e) => { setPassword(e.target.value); setFieldError(null); clear("register-password"); }}
              aria-describedby={errors["register-password"] || fieldError?.startsWith("Mật khẩu") ? "register-password-error" : undefined}
            />
            <PasswordToggle shown={showPassword} onToggle={() => setShowPassword(!showPassword)} />
          </div>
          <FieldError id="register-password" message={errors["register-password"] || (fieldError?.startsWith("Mật khẩu") ? fieldError : null)} />
        </div>

        <button type="submit" disabled={loading || code.length !== 6} className={primaryButtonClass}>
          {loading ? <Loader2 className="size-4 animate-spin" /> : <UserPlus className="size-4" />}
          <span>{loading ? "Đang tạo tài khoản..." : "Tạo tài khoản"}</span>
        </button>
      </form>
    </AuthCard>
  );
}
