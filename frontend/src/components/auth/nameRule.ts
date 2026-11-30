/**
 * Họ tên chỉ gồm chữ cái (mọi ngôn ngữ, kể cả tiếng Việt có dấu), khoảng trắng, dấu nháy đơn, gạch nối và dấu chấm.
 * Không cho số hay ký tự đặc biệt khác. Cùng quy tắc với backend `AuthRequests.NAME_PATTERN`.
 */
export const NAME_PATTERN = /^[\p{L}\p{M}\s'.-]*$/u;
export const NAME_RULE = "Họ và tên chỉ được chứa chữ cái, không được có số hoặc ký tự đặc biệt.";

/** Trả câu lỗi khi tên có ký tự không cho phép, ngược lại `null`. */
export function nameError(value: string): string | null {
  return NAME_PATTERN.test(value) ? null : NAME_RULE;
}
