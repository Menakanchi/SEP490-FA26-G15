package com.vsos.backend.service.common;

import com.vsos.backend.config.AuthProperties;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import com.vsos.backend.service.auth.OtpService;

/**
 * Gửi mã OTP qua SMTP, chạy nền để thời gian phản hồi không phụ thuộc việc có gửi mail hay không
 * (chống dò email). Chưa cấu hình SMTP thì không gửi; không ghi mã OTP vào log.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailService {

    private final JavaMailSenderImpl mailSender;
    private final AuthProperties props;

    /** Đã có tài khoản SMTP để gửi mã chưa. */
    public boolean isConfigured() {
        String username = mailSender.getUsername();
        return username != null && !username.isBlank() && mailSender.getPassword() != null && !mailSender.getPassword().isBlank();
    }

    /** Synchronous: a return means SMTP accepted the message; exceptions must reach the delivery worker. */
    public void sendAccountProvisioning(String toEmail, String name, String loginEmail, String role, String temporaryPassword) {
        if (!isConfigured()) throw new IllegalStateException("SMTP chưa được cấu hình");
        try {
            // Match the existing OTP path: Gmail App Passwords are often pasted with spaces.
            mailSender.setPassword(mailSender.getPassword().replace(" ", ""));
            String from = props.smtpFromEmail() != null && !props.smtpFromEmail().isBlank()
                    ? props.smtpFromEmail() : mailSender.getUsername();
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(toEmail);
            helper.setSubject("[VehicSim] Thông báo cấp tài khoản");
            String passwordLine = temporaryPassword == null
                    ? "Tài khoản đã kích hoạt. Nếu quên mật khẩu, hãy sử dụng chức năng khôi phục trên website."
                    : "Mật khẩu ban đầu: " + temporaryPassword + "\nChỉ mật khẩu của lần cấp hoặc gửi lại gần nhất còn hiệu lực. Hãy xác minh email cá nhân và đổi mật khẩu khi đăng nhập lần đầu.";
            String text = "VehicSim\n\nXin chào " + name + ",\nTài khoản đăng nhập: " + loginEmail
                    + "\nVai trò: " + role + "\n" + passwordLine
                    + "\nWebsite: https://vehicsim.com\n\nĐây là email tự động.";
            String html = "<div style=\"font-family:Arial,sans-serif\"><h2>VehicSim</h2><p>Xin chào "
                    + escape(name) + ",</p><p>Tài khoản đăng nhập: <strong>" + escape(loginEmail)
                    + "</strong><br>Vai trò: " + escape(role) + "</p><p>"
                    + escape(passwordLine).replace("\n", "<br>")
                    + "</p><p>Website: <a href=\"https://vehicsim.com\">https://vehicsim.com</a></p>"
                    + "<p>Đây là email tự động.</p></div>";
            helper.setText(text, html);
            mailSender.send(message);
        } catch (Exception e) {
            // Do not put provider error text or message content in logs or persisted state.
            throw new IllegalStateException("Gửi email cấp tài khoản thất bại");
        }
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    @Async("mailExecutor")
    public void sendOtp(String toEmail, String code, OtpService.Purpose purpose) {
        boolean register = purpose == OtpService.Purpose.REGISTER;
        boolean activation = purpose == OtpService.Purpose.ACTIVATE;
        String title = activation ? "Mã xác minh tài khoản" : register ? "Mã xác minh đăng ký tài khoản" : "Mã đặt lại mật khẩu";
        String action = activation ? "xác minh tài khoản và đổi mật khẩu" : register ? "hoàn tất đăng ký tài khoản" : "đặt lại mật khẩu";
        int ttlMinutes = Math.max(1, props.otpTtlSeconds() / 60);

        String username = mailSender.getUsername();
        if (!isConfigured()) {
            log.warn("SMTP chưa được cấu hình (thiếu SMTP_USER / SMTP_PASSWORD) — không thể gửi mã xác minh");
            return;
        }

        String text = "Mã của bạn để " + action + " trên VehicSim là: " + code + "\n\n"
                + "Mã có hiệu lực trong " + ttlMinutes + " phút và chỉ dùng được một lần.\n"
                + "Nếu bạn không yêu cầu mã này, hãy bỏ qua email.\n\nVehicSim";
        String html = "<div style=\"font-family: Arial, sans-serif; max-width: 480px; margin: 0 auto; padding: 20px;\">"
                + "<p>Mã của bạn để " + action + " trên <strong>VehicSim</strong> là:</p>"
                + "<p style=\"font-size: 32px; letter-spacing: 8px; font-weight: bold; margin: 16px 0;\">" + code + "</p>"
                + "<p>Mã có hiệu lực trong " + ttlMinutes + " phút và chỉ dùng được một lần.</p>"
                + "<p style=\"font-size: 12px; color: #64748b;\">Nếu bạn không yêu cầu mã này, hãy bỏ qua email.</p></div>";
        try {
            // App Password của Gmail hay được dán kèm khoảng trắng.
            mailSender.setPassword(mailSender.getPassword().replace(" ", ""));
            String from = props.smtpFromEmail() != null && !props.smtpFromEmail().isBlank() ? props.smtpFromEmail() : username;
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(toEmail);
            helper.setSubject("[VehicSim] " + title + ": " + code);
            helper.setText(text, html);
            mailSender.send(message);
            log.info("Đã gửi OTP ({}) tới {}", purpose.value(), toEmail);
        } catch (Exception e) {
            // Provider error text can echo message content or recipient data; do not log it.
            log.error("Gửi email xác minh thất bại");
        }
    }
}
