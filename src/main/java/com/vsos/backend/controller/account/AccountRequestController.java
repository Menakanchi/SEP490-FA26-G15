package com.vsos.backend.controller.account;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.security.VehicSimAccess;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser.InvalidExcelException;
import com.vsos.backend.service.accountrequest.AccountRequestService;
import com.vsos.backend.service.accountrequest.AccountDeliveryService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/vehicsim")
public class AccountRequestController {
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final AccountRequestService service;
    private final AccountRequestExcelParser parser;
    private final VehicSimAccess access;
    private final AccountDeliveryService delivery;
    public AccountRequestController(AccountRequestService service, AccountRequestExcelParser parser, VehicSimAccess access, AccountDeliveryService delivery) {
        this.service = service; this.parser = parser; this.access = access; this.delivery = delivery;
    }

    @PostMapping(value = "/account-requests/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> preview(@AuthenticationPrincipal UserDetails user, @RequestPart("file") MultipartFile file) throws IOException {
        long manager = VehicSimAccess.requireMemberManager(user);
        access.limitWrites(manager, "account_request_preview");
        return Map.of("items", service.preview(file.getOriginalFilename(), bytes(file)));
    }
    @PostMapping(value = "/account-requests", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Long> create(@AuthenticationPrincipal UserDetails user, @RequestParam String title,
                                    @RequestParam String description, @RequestPart("file") MultipartFile file) throws IOException {
        long manager = VehicSimAccess.requireMemberManager(user);
        access.limitWrites(manager, "account_request");
        return Map.of("id", service.create(manager, title, description, file.getOriginalFilename(), bytes(file)));
    }
    @GetMapping("/account-requests/template")
    public ResponseEntity<byte[]> template(@AuthenticationPrincipal UserDetails user) {
        VehicSimAccess.requireMemberManager(user);
        return download("mau-yeu-cau-tai-khoan.xlsx", parser.template());
    }
    @GetMapping("/account-requests")
    public Map<String, Object> managerList(@AuthenticationPrincipal UserDetails user,
             @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
             @RequestParam(required = false) String search, @RequestParam(required = false) String status) {
        return service.list(VehicSimAccess.requireMemberManager(user), page, size, search, status);
    }
    @GetMapping("/account-requests/{id}")
    public Map<String, Object> managerDetail(@AuthenticationPrincipal UserDetails user, @PathVariable long id) {
        return service.detail(VehicSimAccess.requireMemberManager(user), id);
    }
    @GetMapping("/account-requests/{id}/attachment")
    public ResponseEntity<byte[]> managerAttachment(@AuthenticationPrincipal UserDetails user, @PathVariable long id) {
        var file = service.attachment(VehicSimAccess.requireMemberManager(user), id);
        return download(file.filename(), file.content());
    }
    @GetMapping("/admin/account-requests")
    public Map<String, Object> adminList(@AuthenticationPrincipal UserDetails user,
             @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
             @RequestParam(required = false) String search, @RequestParam(required = false) String status) {
        VehicSimAccess.requireAdmin(user);
        return service.list(null, page, size, search, status);
    }
    @GetMapping("/admin/account-requests/{id}")
    public Map<String, Object> adminDetail(@AuthenticationPrincipal UserDetails user, @PathVariable long id) {
        VehicSimAccess.requireAdmin(user);
        return service.detail(null, id);
    }
    @GetMapping("/admin/account-requests/{id}/attachment")
    public ResponseEntity<byte[]> adminAttachment(@AuthenticationPrincipal UserDetails user, @PathVariable long id) {
        VehicSimAccess.requireAdmin(user);
        var file = service.attachment(null, id);
        return download(file.filename(), file.content());
    }
    public record RejectRequest(String reason) {}
    @PostMapping("/admin/account-requests/{id}/reject")
    public Map<String, Long> reject(@AuthenticationPrincipal UserDetails user, @PathVariable long id, @RequestBody RejectRequest body) {
        long admin = VehicSimAccess.requireAdmin(user);
        access.limitWrites(admin, "account_request");
        service.reject(admin, id, body.reason());
        return Map.of("id", id);
    }
    @PostMapping("/admin/account-requests/{id}/approve")
    public Map<String, Long> approve(@AuthenticationPrincipal UserDetails user, @PathVariable long id) {
        long admin = VehicSimAccess.requireAdmin(user);
        access.limitWrites(admin, "account_request");
        service.approve(admin, id);
        return Map.of("id", id);
    }
    @PostMapping("/admin/account-requests/items/{id}/resend-email")
    public ResponseEntity<Void> resendEmail(@AuthenticationPrincipal UserDetails user, @PathVariable long id) {
        long admin = VehicSimAccess.requireAdmin(user);
        access.limitWrites(admin, "account_request");
        delivery.retry(id);
        return ResponseEntity.accepted().build();
    }
    @ExceptionHandler(InvalidExcelException.class)
    public ResponseEntity<Map<String, Object>> invalidExcel(InvalidExcelException e) {
        return ResponseEntity.badRequest().body(Map.of("detail", "File Excel không hợp lệ", "errors", e.errors()));
    }
    private static byte[] bytes(MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > MAX_FILE_BYTES) throw new InvalidRequestException("File phải có dữ liệu và không vượt quá 5 MiB");
        return file.getBytes();
    }
    private static ResponseEntity<byte[]> download(String name, byte[] bytes) {
        return ResponseEntity.ok().contentType(XLSX).header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString()).body(bytes);
    }
}
