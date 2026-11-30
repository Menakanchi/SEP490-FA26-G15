"use client";

import React, { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { homeFor, useAuth } from "@/context/AuthContext";
import type { RegisterPayload } from "@/services/api";
import { FieldError, useFieldErrors } from "@/components/auth/useFieldErrors";
import { NAME_RULE, nameError } from "@/components/auth/nameRule";
import { AuthCard, inputClass, labelClass, linkClass, PasswordToggle, primaryButtonClass } from "@/components/auth/AuthCard";
import { Lock, Mail, User as UserIcon, UserPlus, Loader2, Phone, CalendarDays, MapPin } from "lucide-react";

const MIN_PASSWORD_LENGTH = 8;

const GENDERS: { value: NonNullable<RegisterPayload["gender"]>; label: string }[] = [
  { value: "MALE", label: "Nam" },
  { value: "FEMALE", label: "Nữ" },
  { value: "OTHER", label: "Khác" },
];

/**
 * Đăng ký một bước với backend Java (`POST /api/v1/auth/register`): tạo tài khoản
 * EXPERIENCER và đăng nhập luôn. Chưa xác minh email bằng mã OTP — bản này khớp
 * đúng những gì backend Java đang có.
 */
export function OneStepRegisterForm() {
  const { errors, invalid, clear } = useFieldErrors();
  const router = useRouter();
  const { register } = useAuth();

  const [fullName, setFullName] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [phoneNumber, setPhoneNumber] = useState("");
  const [dateOfBirth, setDateOfBirth] = useState("");
  const [gender, setGender] = useState<RegisterPayload["gender"] | "">("");
  const [address, setAddress] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldError(null);
    const names = fullName.trim().split(/\s+/);
    if (names.length < 2 || names.some((part) => !part)) {
      setFieldError("Vui lòng nhập đầy đủ họ và tên.");
      return;
    }
    if (nameError(fullName)) {
      setFieldError(NAME_RULE);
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
      const user = await register({
        email,
        password,
        lastName: names[0],
        middleName: names.slice(1, -1).join(" ") || undefined,
        firstName: names[names.length - 1],
        phoneNumber: phoneNumber.trim() || undefined,
        dateOfBirth: dateOfBirth || undefined,
        gender: gender || undefined,
        address: address.trim() || undefined,
      });
      router.push(homeFor(user.role));
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Đăng ký không thành công. Vui lòng thử lại.");
    } finally {
      setLoading(false);
    }
  };

  return (
    <AuthCard
      title="Tạo tài khoản"
      subtitle="Đăng ký bằng email để bắt đầu vòng kiểm thử AEB / FCW. Đăng ký xong bạn được đăng nhập luôn."
      backHref="/login"
      backLabel="Quay lại trang Đăng nhập"
      error={error}
      footer={
        <>
          Đã có tài khoản?{" "}
          <Link href="/login" className={linkClass}>
            Đăng nhập tại đây
          </Link>
        </>
      }
    >
      <form onSubmit={handleSubmit} className="flex flex-col gap-4">
        <div>
          <label htmlFor="register-name" className={labelClass}><UserIcon className="size-3.5" /> Họ và tên <span className="text-vehicsim-danger">*</span></label>
          <input id="register-name" onInvalid={invalid} aria-invalid={!!errors["register-name"] || !!(fieldError && !fieldError.startsWith("Mật khẩu"))} required autoComplete="name" className={inputClass} placeholder="Nguyễn Văn An" value={fullName} onChange={(e) => { setFullName(e.target.value); setFieldError(null); clear("register-name"); }} aria-describedby={(errors["register-name"] || (fieldError && !fieldError.startsWith("Mật khẩu"))) ? "register-name-error" : undefined} />
          <FieldError id="register-name" message={errors["register-name"] || (fieldError && !fieldError.startsWith("Mật khẩu") ? fieldError : null)} />
        </div>

        <div>
          <label htmlFor="register-email" className={labelClass}>
            <Mail className="size-3.5" /> Email <span className="text-vehicsim-danger">*</span>
          </label>
          <input
            id="register-email"
            onInvalid={invalid} aria-invalid={!!errors["register-email"]}
            type="email"
            maxLength={255}
            required
            autoComplete="email"
            className={inputClass}
            placeholder="ten@vidu.vn"
            value={email}
            onChange={(e) => { setEmail(e.target.value); clear("register-email"); }}
            aria-describedby={errors["register-email"] ? "register-email-error" : undefined}
          />
          <FieldError id="register-email" message={errors["register-email"]} />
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

        <details className="rounded-[14px] border border-solid border-vehicsim-line px-4 py-3 [&[open]>summary]:mb-4">
          <summary className="cursor-pointer text-[13px] font-semibold text-vehicsim-muted">
            Thông tin thêm (không bắt buộc)
          </summary>
          <div className="flex flex-col gap-4">
            <div>
              <label htmlFor="register-phone" className={labelClass}>
                <Phone className="size-3.5" /> Số điện thoại
              </label>
              <input
                id="register-phone"
                type="tel"
                maxLength={30}
                autoComplete="tel"
                className={inputClass}
                placeholder="0901234567"
                value={phoneNumber}
                onChange={(e) => setPhoneNumber(e.target.value)}
              />
            </div>

            <div className="grid grid-cols-2 gap-2">
              <div>
                <label htmlFor="register-dob" className={labelClass}>
                  <CalendarDays className="size-3.5" /> Ngày sinh
                </label>
                <input
                  id="register-dob"
                  type="date"
                  autoComplete="bday"
                  className={inputClass}
                  value={dateOfBirth}
                  max={new Date().toISOString().slice(0, 10)}
                  onChange={(e) => setDateOfBirth(e.target.value)}
                />
              </div>
              <div>
                <label htmlFor="register-gender" className={labelClass}>
                  <UserIcon className="size-3.5" /> Giới tính
                </label>
                <select
                  id="register-gender"
                  className={inputClass}
                  value={gender}
                  onChange={(e) => setGender(e.target.value as RegisterPayload["gender"] | "")}
                >
                  <option value="">Không chọn</option>
                  {GENDERS.map((g) => (
                    <option key={g.value} value={g.value}>
                      {g.label}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div>
              <label htmlFor="register-address" className={labelClass}>
                <MapPin className="size-3.5" /> Địa chỉ
              </label>
              <input
                id="register-address"
                type="text"
                maxLength={500}
                autoComplete="street-address"
                className={inputClass}
                placeholder="Số nhà, đường, quận / huyện, tỉnh / thành"
                value={address}
                onChange={(e) => setAddress(e.target.value)}
              />
            </div>
          </div>
        </details>

        <button type="submit" disabled={loading} className={primaryButtonClass}>
          {loading ? <Loader2 className="size-4 animate-spin" /> : <UserPlus className="size-4" />}
          <span>{loading ? "Đang tạo tài khoản..." : "Tạo tài khoản"}</span>
        </button>
      </form>
    </AuthCard>
  );
}
