package com.vsos.backend.service.accountrequest;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import com.vsos.backend.repository.accountrequest.AccountRequestRepository;
import com.vsos.backend.repository.common.AdminRepository;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import org.springframework.context.ApplicationEventPublisher;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser.InvalidExcelException;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser.Item;
import com.vsos.backend.service.notification.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccountRequestServiceTest {
    private AccountRequestRepository repo;
    private AccountRequestExcelParser parser;
    private NotificationService notifications;
    private AccountRequestService service;
    private AdminRepository admins;
    private LegacyAwarePasswordEncoder passwords;
    private ApplicationEventPublisher events;
    private final byte[] file = {1, 2, 3};
    private final Item item = new Item(2, "Nguyễn", "Văn", "An", "an@example.com", "ENGINEER");

    @BeforeEach void setUp() {
        repo = mock(AccountRequestRepository.class);
        parser = mock(AccountRequestExcelParser.class);
        notifications = mock(NotificationService.class);
        admins = mock(AdminRepository.class);
        passwords = mock(LegacyAwarePasswordEncoder.class);
        events = mock(ApplicationEventPublisher.class);
        service = new AccountRequestService(repo, parser, notifications, admins, passwords, new CompanyEmailGenerator(), events);
        when(parser.parse("accounts.xlsx", file)).thenReturn(List.of(item));
    }

    @Test void previewRejectsExistingAndPendingAccountsWithoutWriting() {
        when(repo.unavailableEmails(List.of("an@example.com"))).thenReturn(Set.of("an@example.com"));
        assertThatThrownBy(() -> service.preview("accounts.xlsx", file))
                .isInstanceOfSatisfying(InvalidExcelException.class, e -> {
                    assertThat(e.errors()).hasSize(1);
                    assertThat(e.errors()).allSatisfy(error -> {
                        assertThat(error.rowNumber()).isEqualTo(2);
                        assertThat(error.column()).isEqualTo("personal_email");
                    });
                });
        verify(repo, never()).insertRequest(anyLong(), anyString(), anyString(), anyString(), any());
        verify(repo, never()).insertItem(anyLong(), anyInt(), anyString(), any(), anyString(), anyString(), anyString());
        verifyNoInteractions(notifications);
    }

    @Test void createPersistsOriginalFileAndRowsThenNotifiesActiveAdmins() {
        when(repo.insertRequest(7, "Request", "Description", "accounts.xlsx", file)).thenReturn(51L);
        when(repo.activeAdmins()).thenReturn(List.of(new Row(Map.of("id", 2L)), new Row(Map.of("id", 3L))));
        assertThat(service.create(7, "  Request  ", " Description ", "accounts.xlsx", file)).isEqualTo(51);
        verify(repo).insertItem(51, 2, "Nguyễn", "Văn", "An", "an@example.com", "ENGINEER");
        verify(notifications).notify(eq(2L), eq(7L), isNull(), eq("SYSTEM"), anyString(), anyString(), eq("ACCOUNT_REQUEST"), eq(51L));
        verify(notifications).notify(eq(3L), eq(7L), isNull(), eq("SYSTEM"), anyString(), anyString(), eq("ACCOUNT_REQUEST"), eq(51L));
    }

    @Test void concurrentPendingDuplicateIsReportedAndNeverNotified() {
        when(repo.insertRequest(anyLong(), anyString(), anyString(), anyString(), any())).thenReturn(51L);
        doThrow(new DuplicateKeyException("duplicate")).when(repo).insertItem(51, 2, "Nguyễn", "Văn", "An", "an@example.com", "ENGINEER");
        assertThatThrownBy(() -> service.create(7, "Request", "Description", "accounts.xlsx", file))
                .isInstanceOfSatisfying(InvalidExcelException.class, e -> assertThat(e.errors().get(0).rowNumber()).isEqualTo(2));
        verifyNoInteractions(notifications);
    }

    @Test void insertsInEmailOrderWithoutChangingExcelRowNumbers() {
        Item laterEmail = new Item(2, "Nguyễn", null, "An", "z@example.com", "ENGINEER");
        Item earlierEmail = new Item(3, "Trần", null, "Bình", "a@example.com", "REVIEWER");
        when(parser.parse("accounts.xlsx", file)).thenReturn(List.of(laterEmail, earlierEmail));
        when(repo.insertRequest(anyLong(), anyString(), anyString(), anyString(), any())).thenReturn(51L);
        service.create(7, "Request", "Description", "accounts.xlsx", file);
        var order = inOrder(repo);
        order.verify(repo).insertItem(51, 3, "Trần", null, "Bình", "a@example.com", "REVIEWER");
        order.verify(repo).insertItem(51, 2, "Nguyễn", null, "An", "z@example.com", "ENGINEER");
    }

    @Test void managerCannotReadAnotherManagersDetailsOrAttachment() {
        when(repo.find(51L, 7L)).thenReturn(null);
        when(repo.findAttachment(51L, 7L)).thenReturn(null);
        assertThatThrownBy(() -> service.detail(7L, 51L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.attachment(7L, 51L)).isInstanceOf(NotFoundException.class);
        verify(repo, never()).items(anyLong());
    }

    @Test void attachmentsUseTheRequestedOwnersScopeAndOriginalBytes() {
        when(repo.findAttachment(51L, 7L)).thenReturn(new Row(Map.of("file_name", "accounts.xlsx", "file_content", file)));
        var attachment = service.attachment(7L, 51L);
        assertThat(attachment.filename()).isEqualTo("accounts.xlsx");
        assertThat(attachment.content()).containsExactly(file);
    }

    @Test void rejectLocksTheRequestAndNotifiesTheOriginalManager() {
        when(repo.lock(51L)).thenReturn(new Row(Map.of("status", "PENDING", "requested_by_user_id", 7L, "title", "Request")));
        service.reject(2, 51, "  Wrong role  ");
        var inOrder = inOrder(repo, notifications);
        inOrder.verify(repo).lock(51);
        inOrder.verify(repo).reject(51, 2, "Wrong role");
        inOrder.verify(notifications).notify(eq(7L), eq(2L), isNull(), eq("SYSTEM"), anyString(), contains("Wrong role"), eq("ACCOUNT_REQUEST"), eq(51L));
    }

    @Test void aProcessedRequestCannotBeRejectedTwice() {
        when(repo.lock(51L)).thenReturn(new Row(Map.of("status", "REJECTED")));
        assertThatThrownBy(() -> service.reject(2, 51, "reason")).isInstanceOf(InvalidRequestException.class);
        verify(repo, never()).reject(anyLong(), anyLong(), anyString());
        verifyNoInteractions(notifications);
    }

    private void pendingApproval() {
        when(repo.lock(51)).thenReturn(new Row(Map.of("id",51L,"status","PENDING","requested_by_user_id",7L,"title","Request")));
        when(repo.lockManager(7)).thenReturn(new Row(Map.of("id",7L,"is_active",true,"role","MANAGER")));
        when(repo.findAttachment(51, null)).thenReturn(new Row(Map.of("file_name","accounts.xlsx","file_content",file)));
        when(repo.approvalItems(51)).thenReturn(List.of(new Row(Map.of("id",81L,"row_number",2,"last_name","Nguyễn",
                "middle_name","Văn","first_name","An","personal_email","an@example.com",
                "pending_personal_email","an@example.com","requested_role","ENGINEER"))));
        when(passwords.encode(anyString())).thenReturn("bcrypt-hash");
        when(admins.createProvisionedUser(anyString(),anyString(),anyString(),any(),anyString(),anyString(),anyString())).thenReturn(99L);
    }

    @Test void approveCreatesAccountOnceAndSchedulesDeliveryAfterTransactionCommit() {
        pendingApproval();
        service.approve(2, 51);
        var order = inOrder(repo, admins, notifications, events);
        order.verify(repo).lock(51);
        order.verify(admins).lockAccountCreation();
        order.verify(repo).lockManager(7);
        order.verify(admins).createProvisionedUser("annv@vehicsim.com", "an@example.com", "Nguyễn", "Văn", "An", "ENGINEER", "bcrypt-hash");
        order.verify(repo).linkUser(81, 99, "annv@vehicsim.com");
        order.verify(repo).approve(51, 2);
        order.verify(notifications).notify(eq(7L), eq(2L), isNull(), eq("SYSTEM"), anyString(), anyString(), eq("ACCOUNT_REQUEST"), eq(51L));
        order.verify(events).publishEvent(new AccountProvisionedEvent(51));
        verify(passwords).encode(argThat(value -> !value.equals("123456789") && value.length() >= 32));
    }

    @Test void approveRejectedOrAlreadyApprovedDoesNotCreateUsers() {
        for (String state : List.of("APPROVED", "REJECTED")) {
            when(repo.lock(51)).thenReturn(new Row(Map.of("status",state)));
            assertThatThrownBy(() -> service.approve(2, 51)).isInstanceOf(InvalidRequestException.class);
        }
        verifyNoInteractions(admins, notifications, events);
    }

    @Test void approveBlocksChangedRequesterOrEmailBeforeCreation() {
        pendingApproval();
        when(repo.lockManager(7)).thenReturn(new Row(Map.of("is_active",false,"role","MANAGER")));
        assertThatThrownBy(() -> service.approve(2,51)).isInstanceOf(InvalidRequestException.class);
        when(repo.lockManager(7)).thenReturn(new Row(Map.of("is_active",true,"role","MANAGER")));
        when(admins.emailOrPersonalEmailExists("an@example.com")).thenReturn(true);
        assertThatThrownBy(() -> service.approve(2,51)).isInstanceOf(InvalidRequestException.class);
        verify(admins, never()).createProvisionedUser(anyString(),anyString(),anyString(),any(),anyString(),anyString(),anyString());
        verify(repo, never()).approve(anyLong(),anyLong());
        verifyNoInteractions(events);
    }

    @Test void generatedEmailUsesNamesAndCollisionSuffixes() {
        CompanyEmailGenerator generator = new CompanyEmailGenerator();
        assertThat(generator.base("Chủ", "Vũ", "Văn")).isEqualTo("chuvv");
        assertThat(generator.base("Bình", "Trần", "Minh")).isEqualTo("binhtm");
        assertThat(generator.base("Hà", "Lê", "Thị Thu")).isEqualTo("haltt");
        assertThat(generator.base("Đức", "Phạm", null)).isEqualTo("ducp");
        assertThat(generator.allocate("An", "Nguyễn", "Văn", value -> value.equals("annv@vehicsim.com") || value.equals("annv2@vehicsim.com")))
                .isEqualTo("annv3@vehicsim.com");
    }

    @Test void adminDetailPreviewsAvailableCompanyEmailButManagerDoesNot() {
        when(repo.find(51, null)).thenReturn(new Row(Map.of("id",51L,"status","PENDING")));
        when(repo.find(51, 7L)).thenReturn(new Row(Map.of("id",51L,"status","PENDING")));
        when(repo.items(51)).thenReturn(List.of(new Row(Map.of("id",81L,"first_name","An","last_name","Nguyễn",
                "middle_name","Văn","email_status","PENDING"))));
        when(admins.emailOrPersonalEmailExists("annv@vehicsim.com")).thenReturn(true);
        var admin = service.detail(null, 51);
        @SuppressWarnings("unchecked") List<Map<String,Object>> adminItems = (List<Map<String,Object>>) admin.get("items");
        assertThat(adminItems.get(0).get("generated_email")).isEqualTo("annv2@vehicsim.com");
        assertThat(admin.get("created_count")).isEqualTo(0);
        var manager = service.detail(7L, 51);
        @SuppressWarnings("unchecked") List<Map<String,Object>> managerItems = (List<Map<String,Object>>) manager.get("items");
        assertThat(managerItems.get(0)).doesNotContainKey("generated_email");
    }
}
