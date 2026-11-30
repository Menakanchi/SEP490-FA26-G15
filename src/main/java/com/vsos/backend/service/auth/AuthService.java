package com.vsos.backend.service.auth;

import com.vsos.backend.common.audit.AuditLog;
import com.vsos.backend.config.AuthProperties;
import com.vsos.backend.dto.auth.AuthResponse;
import com.vsos.backend.dto.auth.LoginRequest;
import com.vsos.backend.dto.auth.RegisterRequest;
import com.vsos.backend.dto.auth.UserDto;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.exception.auth.MfaRequiredException;
import com.vsos.backend.repository.user.RoleRepository;
import com.vsos.backend.repository.user.UserRepository;
import com.vsos.backend.security.CustomUserDetails;
import com.vsos.backend.security.JwtService;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import com.vsos.backend.security.SessionRevokedEvent;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Locale;
import com.vsos.backend.service.common.MailService;

/**
 * Nghiệp vụ xác thực: đăng nhập JWT, đăng ký và quên mật khẩu bằng mã OTP 6 số.
 * Port từ {@code src_python_backup/services/auth/service.py}, giữ hai quy tắc chống dò email:
 * bước xin mã luôn trả lời giống nhau dù email có tồn tại hay không, và đăng nhập sai email
 * hay sai mật khẩu đều là cùng một lỗi (email lạ vẫn tốn đủ một lần băm).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String INVALID_CREDENTIALS = "Email hoặc mật khẩu không đúng";
    private static final String INVALID_OTP = "Mã xác minh không đúng hoặc đã hết hạn. Vui lòng yêu cầu mã mới.";
    private static final String RATE_LIMITED = "Quá nhiều yêu cầu. Vui lòng thử lại sau ít phút.";
    /** ADR-070: bước xin mã đăng ký báo thẳng email đã có tài khoản. */
    static final String EMAIL_TAKEN = "Email này đã có tài khoản. Hãy đăng nhập hoặc dùng Quên mật khẩu.";
    private static final String CANNOT_REGISTER =
            "Không thể tạo tài khoản với thông tin này. Nếu bạn đã có tài khoản, hãy đăng nhập hoặc dùng Quên mật khẩu.";
    /** BCrypt chỉ dùng 72 byte đầu của mật khẩu — dài hơn thì phần sau bị bỏ qua mà người dùng không biết. */
    static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final LegacyAwarePasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final OtpService otpService;
    private final MailService mailService;
    private final AuthProperties props;
    private final MfaService mfaService;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher events;

    @Value("${app.env:development}")
    private String appEnv;

    private RegistrationMode registrationMode = RegistrationMode.ONE_STEP;

    @PostConstruct
    void resolveRegistrationMode() {
        registrationMode = RegistrationMode.resolve(props.registrationMode(), appEnv);
        if (registrationMode == RegistrationMode.CLOSED) {
            log.info("Đăng ký công khai đã tắt (REGISTRATION_MODE=closed); tài khoản do quản trị tạo.");
        }
        if (registrationMode == RegistrationMode.OTP && !mailService.isConfigured()) {
            log.warn("Đăng ký bằng OTP đang bật nhưng SMTP chưa cấu hình (SMTP_USER / SMTP_PASSWORD) — không ai nhận được mã, nên không ai đăng ký được.");
        }
        if (registrationMode == RegistrationMode.ONE_STEP && "production".equalsIgnoreCase(appEnv)) {
            log.warn("REGISTRATION_MODE=one_step ở production: đăng ký không xác minh email (ai cũng tạo được tài khoản bằng email không phải của mình).");
        }
        log.info("Chế độ đăng ký: {}", registrationMode.wire());
    }

    public RegistrationMode registrationMode() {
        return registrationMode;
    }

    /** Chế độ {@code closed}: không có đường tự đăng ký nào; tài khoản do quản trị tạo. */
    private void requireRegistrationOpen() {
        if (registrationMode == RegistrationMode.CLOSED) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Đăng ký công khai đang tắt. Hãy liên hệ quản trị viên để được cấp tài khoản.");
        }
    }

    // ------------------------------------------------------------------ đăng nhập

    @Transactional
    public AuthResponse login(LoginRequest request, String clientIp) {
        if (otpService.hitRateLimit("login_ip", clientIp, props.loginAttemptsPerIp())) {
            AuditLog.event("auth.login", "blocked", "reason", "rate_limited_ip", "ip", clientIp);
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, RATE_LIMITED);
        }
        String email = normalize(request.getEmail());
        // Reserve before checking the password, so concurrent requests cannot all pass the limit.
        String attempt = otpService.reserveLogin(email, props.loginAttemptsPerAccount());
        if (attempt == null) {
            AuditLog.event("auth.login", "blocked", "reason", "rate_limited_account", "user", email, "ip", clientIp);
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, RATE_LIMITED);
        }
        boolean success = false;
        boolean awaitingMfa = false;
        try {
            String rawPassword = request.getPassword();

            User user = userRepository.findLockedByEmail(email).orElse(null);
            if (user == null) {
                passwordEncoder.matches(rawPassword, passwordEncoder.dummyHash());
                AuditLog.event("auth.login", "failure", "reason", "bad_credentials", "user", email, "ip", clientIp);
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
            }
            entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
            if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
                AuditLog.event("auth.login", "failure", "reason", "bad_credentials", "user", email, "ip", clientIp);
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
            }
            if (Boolean.FALSE.equals(user.getIsActive())) {
                AuditLog.event("auth.login", "failure", "reason", "account_disabled", "user", email, "user_id", user.getId(), "ip", clientIp);
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tài khoản đã bị khoá. Vui lòng liên hệ quản trị viên.");
            }
            if (!mfaService.verifyForLogin(user.getId(), request.getMfaCode())) {
                awaitingMfa = request.getMfaCode() == null || request.getMfaCode().isBlank();
                throw new MfaRequiredException();
            }
            if (passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
                user.setPasswordHash(passwordEncoder.encode(rawPassword)); // hash PBKDF2 cũ -> BCrypt
            }
            // The locked user row serializes successful logins across all backend instances.
            // Increment only after both factors pass; old JWTs (including legacy tokens) then fail.
            user.setAuthVersion(Math.addExact(user.getAuthVersion(), 1L));
            user.setLastLoginAt(LocalDateTime.now());
            User saved = userRepository.saveAndFlush(user);
            AuthResponse response = sessionFor(saved);
            long userId = saved.getId();
            events.publishEvent(new SessionRevokedEvent(userId)); // token cũ đã vô hiệu: kênh sống lâu mở bằng nó phải đóng
            String role = roleOf(saved);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    AuditLog.event("auth.login", status == STATUS_COMMITTED ? "success" : "unconfirmed",
                            "user", email, "user_id", userId, "role", role, "ip", clientIp);
                }
            });
            success = true;
            return response;
        } finally {
            if (awaitingMfa) otpService.finishLoginAwaitingMfa(email, attempt);
            else otpService.finishLogin(email, attempt, success);
        }
    }

    // ------------------------------------------------------------------ đăng ký

    /**
     * Đăng ký một bước, không xác minh email (route {@code POST /auth/register}). Có giới hạn theo IP; email / số điện
     * thoại trùng trả cùng một câu chung — không xác nhận tài khoản nào đã tồn tại. (Vẫn còn một "oracle": thành công
     * nghĩa là email mới. Chống triệt để cần xác minh email qua OTP — TD-35.)
     */
    @Transactional
    public AuthResponse register(RegisterRequest request, String clientIp) {
        requireRegistrationOpen();
        if (registrationMode == RegistrationMode.OTP) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Đăng ký một bước đã tắt. Hãy đăng ký bằng mã xác minh gửi qua email.");
        }
        if (otpService.hitRateLimit("register_ip", clientIp, props.registerRequestsPerIp())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, RATE_LIMITED);
        }
        requirePasswordFitsBcrypt(request.getPassword());
        String email = normalize(request.getEmail());
        rejectInternalDomain(email);
        lockAccountCreation();
        String phone = request.getPhoneNumber() == null ? null : request.getPhoneNumber().trim();
        if (userRepository.existsByEmail(email) || userRepository.existsByPersonalEmail(email)
                || (phone != null && !phone.isEmpty() && userRepository.existsByPhoneNumber(phone))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, CANNOT_REGISTER);
        }
        User user = User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .role(selfRegisteredRole())
                .isActive(true)
                .lastName(request.getLastName())
                .middleName(request.getMiddleName())
                .firstName(request.getFirstName())
                .dateOfBirth(request.getDateOfBirth())
                .gender(request.getGender())
                .phoneNumber(phone == null || phone.isEmpty() ? null : phone)
                .address(request.getAddress())
                .bio(request.getBio())
                .build();
        User saved = userRepository.save(user);
        AuditLog.event("auth.register", "success", "mode", "one_step", "user", email, "user_id", saved.getId(), "ip", clientIp);
        return sessionFor(saved);
    }

    /**
     * Bước 1 đăng ký: chỉ gửi mã khi email chưa có tài khoản. Email đã có tài khoản thì báo ngay (ADR-070) để người dùng
     * biết đường đăng nhập / quên mật khẩu; hạn mức theo IP chạy trước nên mỗi IP chỉ dò được vài email mỗi cửa sổ.
     */
    public void requestRegistration(String email, String clientIp) {
        requireRegistrationOpen();
        checkOtpRequestRate(clientIp);
        String normalized = normalize(email);
        rejectInternalDomain(normalized);
        if (userRepository.existsByEmail(normalized) || userRepository.existsByPersonalEmail(normalized)) {
            AuditLog.event("auth.register_request", "rejected", "reason", "email_taken", "ip", clientIp);
            throw new ResponseStatusException(HttpStatus.CONFLICT, EMAIL_TAKEN);
        }
        otpService.issue(OtpService.Purpose.REGISTER, normalized)
                .ifPresent(code -> mailService.sendOtp(normalized, code, OtpService.Purpose.REGISTER));
    }

    /**
     * Bước 2 đăng ký: mã đúng mới tạo tài khoản, nên chỉ email chứng minh được là của mình mới vào DB.
     * Kiểm mã trước khi tra email để người chưa có mã hợp lệ không biết email đã đăng ký hay chưa.
     */
    @Transactional
    public AuthResponse completeRegistration(String email, String code, String fullName, String password) {
        requireRegistrationOpen();
        requirePasswordFitsBcrypt(password);
        String normalized = normalize(email);
        rejectInternalDomain(normalized);
        if (!otpService.verify(OtpService.Purpose.REGISTER, normalized, code)) {
            AuditLog.event("auth.register", "failure", "mode", "otp", "reason", "invalid_code", "user", normalized);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_OTP);
        }
        lockAccountCreation();
        if (userRepository.existsByEmail(normalized) || userRepository.existsByPersonalEmail(normalized)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, EMAIL_TAKEN);
        }
        String[] names = splitFullName(fullName);
        User user = User.builder()
                .email(normalized)
                .passwordHash(passwordEncoder.encode(password))
                .role(selfRegisteredRole())
                .isActive(true)
                .lastName(names[0])
                .middleName(names[1])
                .firstName(names[2])
                .lastLoginAt(LocalDateTime.now())
                .build();
        User saved = userRepository.save(user);
        AuditLog.event("auth.register", "success", "mode", "otp", "user", normalized, "user_id", saved.getId());
        return sessionFor(saved);
    }

    // ------------------------------------------------------------------ quên mật khẩu

    public void requestPasswordReset(String email, String clientIp) {
        checkOtpRequestRate(clientIp);
        String normalized = normalize(email);
        User user = userRepository.findByEmail(normalized).orElse(null);
        if (user == null || Boolean.FALSE.equals(user.getIsActive())) {
            return;
        }
        // Shared account quota remains stable even if login or password rotation changes auth_version.
        if (otpService.hitRateLimit("otp_user", Long.toString(user.getId()), props.otpRequestsPerIp())) return;
        String recipient = otpRecipient(user);
        String identity = otpIdentity(user);
        otpService.issue(OtpService.Purpose.RESET, identity)
                .ifPresent(code -> mailService.sendOtp(recipient, code, OtpService.Purpose.RESET));
    }

    /** Đổi hash mật khẩu thì pwv đổi và mọi JWT cấp trước đó hết hiệu lực. */
    @Transactional
    public void resetPassword(String email, String code, String newPassword) {
        requirePasswordFitsBcrypt(newPassword);
        String normalized = normalize(email);
        User user = userRepository.findLockedByEmail(normalized).orElse(null);
        if (user == null || Boolean.FALSE.equals(user.getIsActive())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_OTP);
        }
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        if (!otpService.verify(OtpService.Purpose.RESET, otpIdentity(user), code)) {
            AuditLog.event("auth.password_reset", "failure", "reason", "invalid_code", "user", normalized);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_OTP);
        }
        if (Boolean.TRUE.equals(user.getMustChangePassword()) && passwordEncoder.matches(newPassword, user.getPasswordHash()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mật khẩu mới phải khác mật khẩu ban đầu.");
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        // For a provisioned user this OTP was sent to the personal email; reset completes activation too.
        if (Boolean.TRUE.equals(user.getMustChangePassword()) && user.getPersonalEmail() != null
                && !user.getPersonalEmail().isBlank()) user.setMustChangePassword(false);
        user.setAuthVersion(Math.addExact(user.getAuthVersion(), 1L));
        userRepository.save(user);
        events.publishEvent(new SessionRevokedEvent(user.getId()));
        AuditLog.event("auth.password_reset", "success", "user", normalized, "user_id", user.getId());
    }

    // ------------------------------------------------------------------ đã đăng nhập

    /** Send a personal-email verification OTP for a restricted provisioning session. */
    @Transactional
    public void requestActivation(String email, long expectedAuthVersion, String clientIp) {
        checkOtpRequestRate(clientIp);
        User user = requireRestrictedUser(email, expectedAuthVersion);
        if (otpService.hitRateLimit("otp_user", Long.toString(user.getId()), props.otpRequestsPerIp()))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, RATE_LIMITED);
        String recipient = user.getPersonalEmail();
        if (recipient == null || recipient.isBlank())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Không có email cá nhân để xác minh. Hãy liên hệ quản trị viên.");
        otpService.issue(OtpService.Purpose.ACTIVATE, otpIdentity(user))
                .ifPresent(code -> mailService.sendOtp(recipient, code, OtpService.Purpose.ACTIVATE));
    }

    @Transactional
    public AuthResponse completeActivation(String email, long expectedAuthVersion, String code, String newPassword) {
        requirePasswordFitsBcrypt(newPassword);
        User user = requireRestrictedUser(email, expectedAuthVersion);
        if (user.getPersonalEmail() == null || user.getPersonalEmail().isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_OTP);
        if (passwordEncoder.matches(newPassword, user.getPasswordHash()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mật khẩu mới phải khác mật khẩu ban đầu.");
        if (!otpService.verify(OtpService.Purpose.ACTIVATE, otpIdentity(user), code))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_OTP);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        user.setAuthVersion(Math.addExact(user.getAuthVersion(), 1L));
        User saved = userRepository.saveAndFlush(user);
        events.publishEvent(new SessionRevokedEvent(saved.getId()));
        return sessionFor(saved);
    }

    private User requireRestrictedUser(String email, long expectedAuthVersion) {
        User user = userRepository.findLockedByEmail(email).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập không hợp lệ."));
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        if (Boolean.FALSE.equals(user.getIsActive()) || !Boolean.TRUE.equals(user.getMustChangePassword())
                || user.getAuthVersion() == null || user.getAuthVersion() != expectedAuthVersion)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập không hợp lệ.");
        return user;
    }

    private static String otpRecipient(User user) {
        return user.getPersonalEmail() == null || user.getPersonalEmail().isBlank()
                ? user.getEmail() : user.getPersonalEmail();
    }

    /** Bind internal OTP to user, recipient, session generation and password. */
    private String otpIdentity(User user) {
        return "user:" + user.getId() + ":" + user.getAuthVersion() + ":"
                + jwtService.keyedDigest(otpRecipient(user).toLowerCase(Locale.ROOT) + ":" + user.getPasswordHash(), 64);
    }

    private static void rejectInternalDomain(String email) {
        if (email.endsWith("@vehicsim.com"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, CANNOT_REGISTER);
    }

    private void lockAccountCreation() {
        roleRepository.findLockedByCode(RoleCode.EXPERIENCER)
                .orElseThrow(() -> new IllegalStateException("Default registration role missing"));
    }

    public void logout(String token) {
        jwtService.revoke(token);
        // Token đã hợp lệ (revoke xác minh chữ ký); đóng luôn các kênh sống lâu mở bằng nó.
        userRepository.findByEmail(jwtService.extractUsername(token)).ifPresent(user -> events.publishEvent(new SessionRevokedEvent(user.getId())));
    }

    @Transactional(readOnly = true)
    public UserDto getCurrentUser(String email) {
        return UserDto.fromEntity(requireUser(email));
    }

    /** {@code PUT /auth/me}: đổi họ tên (frontend gửi một chuỗi {@code full_name}). */
    @Transactional
    public UserDto updateProfile(String email, String fullName) {
        User user = requireUser(email);
        String[] names = splitFullName(fullName);
        user.setLastName(names[0]);
        user.setMiddleName(names[1]);
        user.setFirstName(names[2]);
        return UserDto.fromEntity(userRepository.save(user));
    }

    /**
     * Đổi mật khẩu khi đang đăng nhập và trả <b>phiên mới</b>: đổi hash làm token hiện tại hết khớp
     * (các thiết bị khác bị đăng xuất), nên chính người vừa đổi cũng cần token mới ngay tại đây.
     */
    @Transactional
    public AuthResponse changePassword(String email, String oldPassword, String newPassword, long expectedAuthVersion) {
        requirePasswordFitsBcrypt(newPassword);
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập không hợp lệ."));
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        if (user.getAuthVersion() != expectedAuthVersion || Boolean.FALSE.equals(user.getIsActive()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập không hợp lệ.");
        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            AuditLog.event("auth.password_change", "failure", "reason", "wrong_old_password", "user", email, "user_id", user.getId());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mật khẩu hiện tại không đúng");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        User saved = userRepository.save(user);
        events.publishEvent(new SessionRevokedEvent(saved.getId())); // client nhận token mới và nối lại kênh bằng token đó
        AuditLog.event("auth.password_change", "success", "user", email, "user_id", saved.getId());
        return sessionFor(saved);
    }

    // ------------------------------------------------------------------ helpers

    private static String roleOf(User user) {
        return user.getRole() == null ? null : String.valueOf(user.getRole().getCode());
    }

    private AuthResponse sessionFor(User user) {
        return AuthResponse.of(
                jwtService.generateToken(new CustomUserDetails(user)),
                UserDto.fromEntity(user),
                jwtService.expiresInSeconds());
    }

    private User requireUser(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Chưa đăng nhập hoặc phiên đăng nhập đã hết hạn"));
    }

    private void checkOtpRequestRate(String clientIp) {
        if (otpService.hitRateLimit("otp_ip", clientIp, props.otpRequestsPerIp())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, RATE_LIMITED);
        }
    }

    /** Người tự đăng ký luôn nhận role EXPERIENCER (ADR-035). */
    private Role selfRegisteredRole() {
        return roleRepository.findByCode(RoleCode.EXPERIENCER)
                .orElseGet(() -> roleRepository.save(Role.builder()
                        .code(RoleCode.EXPERIENCER)
                        .name("Experiencer")
                        .description("Người dùng độc lập tự đăng ký")
                        .build()));
    }

    /** Chặn mật khẩu dài hơn 72 byte (ký tự có dấu chiếm 2–3 byte) thay vì để BCrypt âm thầm cắt. */
    static void requirePasswordFitsBcrypt(String password) {
        if (password != null && password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Mật khẩu quá dài: tối đa " + BCRYPT_MAX_BYTES + " byte (ký tự có dấu chiếm 2–3 byte)");
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Tách họ tên theo thói quen tiếng Việt: từ đầu là họ, từ cuối là tên, phần giữa là tên đệm.
     * Một từ duy nhất thì coi là tên (họ để trống).
     *
     * @return {họ, tên đệm hoặc null, tên}
     * @throws ResponseStatusException 400 khi họ, tên đệm hoặc tên dài quá {@value #NAME_PART_MAX} ký tự (độ rộng cột);
     *         báo lỗi thay vì cắt bớt để không lưu thiếu tên mà người dùng không biết (UserManagement-10)
     */
    static String[] splitFullName(String fullName) {
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) {
            return new String[]{"", null, fit(parts[0], "Tên")};
        }
        String middle = parts.length > 2
                ? String.join(" ", java.util.Arrays.copyOfRange(parts, 1, parts.length - 1))
                : null;
        return new String[]{fit(parts[0], "Họ"), middle == null || middle.isEmpty() ? null : fit(middle, "Tên đệm"),
                fit(parts[parts.length - 1], "Tên")};
    }

    /** Cột {@code last_name}/{@code middle_name}/{@code first_name} rộng 80 ký tự. */
    static final int NAME_PART_MAX = 80;

    private static String fit(String part, String label) {
        if (part.length() > NAME_PART_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    label + " tối đa " + NAME_PART_MAX + " ký tự (đang có " + part.length() + "). Hãy rút gọn rồi lưu lại.");
        }
        return part;
    }
}
