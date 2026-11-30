"use client";

import { useState, type FormEvent } from "react";

/** Hiển thị kiểm tra mặc định của trình duyệt ngay cạnh ô tương ứng. */
export function useFieldErrors() {
  const [errors, setErrors] = useState<Record<string, string>>({});
  function invalid(event: FormEvent<HTMLInputElement>) {
    event.preventDefault();
    const field = event.currentTarget;
    const message = field.validity.valueMissing ? "Vui lòng điền thông tin này."
      : field.validity.typeMismatch ? "Vui lòng nhập email hợp lệ."
      : field.validity.tooShort ? `Vui lòng nhập ít nhất ${field.minLength} ký tự.`
      : field.validity.rangeOverflow ? "Giá trị vượt quá giới hạn cho phép."
      : "Vui lòng kiểm tra thông tin này.";
    setErrors(previous => ({ ...previous, [field.id]: message }));
  }
  function clear(id: string) { setErrors(previous => { const next = { ...previous }; delete next[id]; return next; }); }
  function setField(id: string, message: string) { setErrors(previous => ({ ...previous, [id]: message })); }
  return { errors, invalid, clear, setField };
}

export function FieldError({ id, message }: { id: string; message?: string | null }) {
  return message ? <p id={`${id}-error`} role="alert" className="mt-1 text-sm text-vehicsim-danger">{message}</p> : null;
}
