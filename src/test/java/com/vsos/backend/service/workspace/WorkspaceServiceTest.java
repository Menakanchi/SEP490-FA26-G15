package com.vsos.backend.service.workspace;

import com.vsos.backend.dto.workspace.WorkspaceDtos.MemberItem;
import com.vsos.backend.dto.workspace.WorkspaceDtos.MemberProfile;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.dto.workspace.WorkspaceDtos.RemoveMemberResult;
import com.vsos.backend.dto.workspace.WorkspaceDtos.UserRef;
import com.vsos.backend.dto.workspace.WorkspaceDtos.WorkspaceSummary;
import com.vsos.backend.repository.workspace.WorkspaceRepository;
import com.vsos.backend.repository.workspace.WorkspaceRepository.UserAccount;
import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import com.vsos.backend.service.notification.NotificationService;

/**
 * Luật quản lý workspace (M1…M5, ADR-035 / ADR-038 / ADR-045): Manager chỉ thấy workspace mình được gán (khác thì 404), ADMIN thấy
 * tất cả; chỉ thêm tài khoản EXPERIENCER đang hoạt động và cấp role ENGINEER / REVIEWER cho người đó; bớt khỏi workspace cuối cùng
 * thì role đã cấp trả về EXPERIENCER; workspace lưu trữ không đổi thành viên; chủ project chưa bớt được.
 */
class WorkspaceServiceTest {

    private static final long MANAGER = 5L;
    private static final long OTHER_MANAGER = 6L;
    private static final long WS = 10L;
    private static final long ENGINEER = 20L;

    private WorkspaceRepository repo;
    private NotificationService notifications;
    private WorkspaceChatHub chat;
    private WorkspaceService service;

    @BeforeEach
    void setUp() {
        repo = mock(WorkspaceRepository.class);
        notifications = mock(NotificationService.class);
        chat = mock(WorkspaceChatHub.class);
        service = new WorkspaceService(repo, notifications, chat);
        when(repo.find(WS)).thenReturn(workspace("ACTIVE"));
        when(repo.lockActiveWorkspace(WS)).thenReturn(true);
        when(repo.lockActiveWorkspaceForMessage(WS)).thenReturn(true);
    }

    private static WorkspaceSummary workspace(String status) {
        return new WorkspaceSummary(WS, "AEB Pedestrian", null, status, new UserRef(MANAGER, "Quản Lý", "m@example.com"), 1, 1, 0,
                LocalDateTime.now());
    }

    private static MemberItem member(long userId) {
        return new MemberItem(userId, "Kỹ Sư", "e@example.com", "ENGINEER", true, LocalDateTime.now(), null, 0, 0, 0);
    }

    // ------------------------------------------------------------------ M1–M3: phạm vi xem

    @Test
    void managerOnlyListsTheirOwnWorkspacesWhileAdminSeesAll() {
        service.listWorkspaces(MANAGER, "MANAGER");
        verify(repo).listManagedBy(MANAGER);
        verify(repo, never()).listAll();

        service.listWorkspaces(1L, "ADMIN");
        verify(repo).listAll();
    }

    @Test
    void anotherManagersWorkspaceLooksLikeItDoesNotExist() {
        assertThatThrownBy(() -> service.detail(OTHER_MANAGER, WS)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.members(OTHER_MANAGER, WS)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.addMember(OTHER_MANAGER, "MANAGER", WS, ENGINEER, "ENGINEER")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.removeMember(OTHER_MANAGER, "MANAGER", WS, ENGINEER)).isInstanceOf(NotFoundException.class);
        verify(repo, never()).addMember(anyLong(), anyLong(), anyLong(), any());
        verify(repo, never()).setRole(anyLong(), anyString());
        verify(repo, never()).removeMember(anyLong(), anyLong());
    }

    @Test
    void missingWorkspaceIsNotFound() {
        assertThatThrownBy(() -> service.detail(MANAGER, 99L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void managerAndMembersReadTheWorkspaceButOutsidersDoNot() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        assertThat(service.detail(MANAGER, WS).workspace().id()).isEqualTo(WS);
        assertThat(service.detail(ENGINEER, WS).workspace().id()).isEqualTo(WS);
        assertThat(service.members(ENGINEER, WS)).isEmpty();
        assertThatThrownBy(() -> service.detail(1L, WS)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.members(1L, WS)).isInstanceOf(NotFoundException.class);
        verify(repo, times(2)).projectsOf(WS);
    }

    // ------------------------------------------------------------------ M2: sửa thông tin, chat

    @Test
    void theAssignedManagerRenamesTheWorkspaceWithTrimmedValues() {
        service.updateInfo(MANAGER, "MANAGER", WS, "  AEB đêm mưa  ", "   ");
        verify(repo).updateInfo(WS, "AEB đêm mưa", null);
        verify(repo, times(2)).find(WS);
    }

    @Test
    void workspaceInfoCannotBeChangedByOthersWhenArchivedOrToADuplicateName() {
        assertThatThrownBy(() -> service.updateInfo(OTHER_MANAGER, "MANAGER", WS, "Mới", null)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.updateInfo(ENGINEER, "MANAGER", WS, "Mới", null)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.updateInfo(MANAGER, "MANAGER", 99L, "Mới", null)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.updateInfo(MANAGER, "MANAGER", WS, " ", null)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.updateInfo(MANAGER, "MANAGER", WS, "x".repeat(151), null))
                .isInstanceOf(InvalidRequestException.class);
        when(repo.nameTaken("Trùng", WS)).thenReturn(true);
        assertThatThrownBy(() -> service.updateInfo(MANAGER, "MANAGER", WS, "Trùng", null)).hasMessageContaining("đã được sử dụng");
        when(repo.find(WS)).thenReturn(workspace("ARCHIVED"));
        assertThatThrownBy(() -> service.updateInfo(MANAGER, "MANAGER", WS, "Mới", null)).hasMessageContaining("lưu trữ");
        verify(repo, never()).updateInfo(anyLong(), any(), any());
    }

    @Test
    void realtimeChatOpensOnlyForTheManagerAndMembersAndSentMessagesArePushed() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        when(repo.insertMessage(WS, ENGINEER, "Đã chạy xong baseline", null)).thenReturn(77L);

        service.openChatStream(ENGINEER, WS);
        service.openChatStream(MANAGER, WS);
        verify(chat).subscribe(WS, ENGINEER);
        verify(chat).subscribe(WS, MANAGER);
        assertThatThrownBy(() -> service.openChatStream(1L, WS)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.openChatStream(ENGINEER, 99L)).isInstanceOf(NotFoundException.class);
        verify(chat, never()).subscribe(anyLong(), eq(1L));

        service.sendMessage(ENGINEER, WS, "  Đã chạy xong baseline ");
        verify(chat).publish(org.mockito.ArgumentMatchers.argThat(m -> m.id() == 77L && m.workspaceId() == WS
                && "Đã chạy xong baseline".equals(m.messageText())));
        assertThatThrownBy(() -> service.sendMessage(ENGINEER, WS, " ")).isInstanceOf(InvalidRequestException.class);
        verify(chat, times(1)).publish(any());
    }

    @Test
    void messagesAreSentUnderAnExclusiveWorkspaceLockSoIdsCommitInOrderAndArchivedWorkspacesRefuse() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        when(repo.insertMessage(WS, ENGINEER, "một", null)).thenReturn(1L);

        service.sendMessage(ENGINEER, WS, "một");
        verify(repo).lockActiveWorkspaceForMessage(WS);
        verify(repo, never()).lockActiveWorkspace(WS);

        when(repo.lockActiveWorkspaceForMessage(WS)).thenReturn(false);   // lưu trữ xen vào giữa lúc chờ khoá
        assertThatThrownBy(() -> service.sendMessage(ENGINEER, WS, "hai")).isInstanceOf(InvalidRequestException.class).hasMessageContaining("lưu trữ");
        verify(repo, times(1)).insertMessage(anyLong(), anyLong(), any(), any());
    }

    @Test
    void resendingWithTheSameClientIdReturnsTheStoredMessageWithoutANewRowOrPush() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        when(repo.insertMessage(WS, ENGINEER, "Đã chạy xong", "client-id-0001")).thenReturn(9L);

        var first = service.sendMessage(ENGINEER, WS, "Đã chạy xong", "client-id-0001");
        verify(repo).insertMessage(WS, ENGINEER, "Đã chạy xong", "client-id-0001");
        verify(chat, times(1)).publish(any());

        // Lần gửi lại: tin đã có (lần trước mất phản hồi giữa đường) nên trả đúng tin cũ.
        when(repo.findMessageByClientId(WS, ENGINEER, "client-id-0001")).thenReturn(first);
        var again = service.sendMessage(ENGINEER, WS, "  Đã chạy xong  ", "client-id-0001");
        assertThat(again.id()).isEqualTo(9L);
        verify(repo, times(1)).insertMessage(anyLong(), anyLong(), any(), any());
        verify(chat, times(1)).publish(any());
    }

    @Test
    void reusingAClientIdForDifferentTextIsRefusedAndABlankIdCountsAsNone() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        var stored = new com.vsos.backend.dto.workspace.WorkspaceDtos.ChatMessage(5L, WS, null, "nội dung cũ", java.time.LocalDateTime.now(), null);
        when(repo.findMessageByClientId(WS, ENGINEER, "client-id-0002")).thenReturn(stored);

        assertThatThrownBy(() -> service.sendMessage(ENGINEER, WS, "nội dung khác", "client-id-0002"))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("Mã tin nhắn");
        verify(repo, never()).insertMessage(anyLong(), anyLong(), any(), any());

        when(repo.insertMessage(WS, ENGINEER, "xin chào", null)).thenReturn(6L);
        assertThat(service.sendMessage(ENGINEER, WS, "xin chào", "  ").id()).isEqualTo(6L);
        verify(repo, never()).findMessageByClientId(WS, ENGINEER, "  ");
    }

    @Test
    void chatReturnsTheLatestPageOrOnlyNewerMessagesAndHidesOtherWorkspaces() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        service.listMessages(ENGINEER, WS, 50, null, null);
        verify(repo).listMessages(WS, 50, null, null);
        service.listMessages(MANAGER, WS, 1000, 42L, null);
        verify(repo).listMessages(WS, 200, 42L, null);
        service.listMessages(ENGINEER, WS, 50, null, 42L);
        verify(repo).listMessages(WS, 50, null, 42L);
        assertThatThrownBy(() -> service.listMessages(ENGINEER, WS, 50, -1L, null)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.listMessages(ENGINEER, WS, 50, null, 0L)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.listMessages(ENGINEER, WS, 50, 10L, 42L)).hasMessageContaining("một mốc");
        assertThatThrownBy(() -> service.listMessages(1L, WS, 50, null, 42L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.sendMessage(1L, WS, "xin chào")).isInstanceOf(NotFoundException.class);
        verify(repo, never()).insertMessage(anyLong(), anyLong(), any(), any());
    }

    @Test
    void candidateSearchOnlyAnswersAnExactEmailAndNeverListsUsers() {
        service.candidates(MANAGER, "MANAGER", WS, "  eng@example.com ");
        verify(repo).candidateByEmail(WS, "eng@example.com");

        // Trống, chỉ khoảng trắng, tên người hoặc một phần email: rỗng và không chạm DB.
        for (String q : new String[] {null, "", "   ", "eng", "Nguyễn Văn A", "@example.com", "eng@"}) {
            org.mockito.Mockito.clearInvocations(repo);
            assertThat(service.candidates(MANAGER, "MANAGER", WS, q)).as("q=" + q).isEmpty();
            verify(repo, never()).candidateByEmail(anyLong(), any());
        }
        assertThatThrownBy(() -> service.candidates(MANAGER, "MANAGER", WS, "x".repeat(250) + "@e.com"))
                .isInstanceOf(InvalidRequestException.class);
        // Manager của workspace khác vẫn 404, kể cả với email đúng.
        assertThatThrownBy(() -> service.candidates(1L, "MANAGER", WS, "eng@example.com")).isInstanceOf(NotFoundException.class);
    }

    // ------------------------------------------------------------------ M4: thêm

    @Test
    void addingAnExperiencerGrantsTheChosenRoleAndRecordsIt() {
        for (String granted : List.of("ENGINEER", "REVIEWER")) {
            when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "e@example.com", "EXPERIENCER", true));
            when(repo.membersOf(WS)).thenReturn(List.of(member(ENGINEER)));

            assertThat(service.addMember(MANAGER, "ADMIN", WS, ENGINEER, granted).userId()).isEqualTo(ENGINEER);

            InOrder order = inOrder(repo);
            order.verify(repo).setRole(ENGINEER, granted);
            order.verify(repo).addMember(WS, ENGINEER, MANAGER, null);
        }
        verify(notifications).notify(eq(ENGINEER), eq(MANAGER), eq(WS), eq("MEMBER_ADDED"), contains("AEB Pedestrian"),
                contains("vai trò Kỹ sư"), eq("WORKSPACE"), eq(WS));
        verify(notifications).notify(eq(ENGINEER), eq(MANAGER), eq(WS), eq("MEMBER_ADDED"), contains("AEB Pedestrian"),
                contains("vai trò Người duyệt"), eq("WORKSPACE"), eq(WS));
    }

    @Test
    void managerCannotPromoteExperiencerDirectly() {
        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "e@example.com", "EXPERIENCER", true));
        assertThatThrownBy(() -> service.addMember(MANAGER, "MANAGER", WS, ENGINEER, "ENGINEER"))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("Admin");
        verify(repo, never()).setRole(anyLong(), anyString());
        verify(repo, never()).addMember(anyLong(), anyLong(), anyLong(), any());
        verifyNoInteractions(notifications);
    }

    @Test
    void theGrantedRoleMustBeEngineerOrReviewer() {
        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "x@example.com", "EXPERIENCER", true));
        for (String granted : java.util.Arrays.asList(null, "", "ADMIN", "MANAGER", "EXPERIENCER", "engineer")) {
            assertThatThrownBy(() -> service.addMember(MANAGER, "MANAGER", WS, ENGINEER, granted))
                    .as("cấp role %s", granted).isInstanceOf(InvalidRequestException.class).hasMessageContaining("Chọn vai trò");
        }
        verify(repo, never()).setRole(anyLong(), anyString());
        verify(repo, never()).addMember(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void adminsAndManagersCannotJoinAsMembers() {
        for (String role : List.of("ADMIN", "MANAGER")) {
            when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "x@example.com", role, true));
            assertThatThrownBy(() -> service.addMember(MANAGER, "MANAGER", WS, ENGINEER, "ENGINEER"))
                    .as("%s không thêm được", role).isInstanceOf(InvalidRequestException.class).hasMessageContaining(role);
        }
        verify(repo, never()).setRole(anyLong(), anyString());
        verify(repo, never()).addMember(anyLong(), anyLong(), anyLong(), any());
        verifyNoInteractions(notifications);
    }

    @Test
    void existingEngineerAndReviewerKeepTheirRoleAndGrantProvenance() {
        when(repo.membersOf(WS)).thenReturn(List.of(member(ENGINEER)));
        for (String role : List.of("ENGINEER", "REVIEWER")) {
            when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "x@example.com", role, true));
            when(repo.existingGrantedRole(ENGINEER, role)).thenReturn(null, role);
            service.addMember(MANAGER, "MANAGER", WS, ENGINEER, role);
            service.addMember(MANAGER, "MANAGER", WS, ENGINEER, role);
            verify(repo).addMember(WS, ENGINEER, MANAGER, null);
            verify(repo).addMember(WS, ENGINEER, MANAGER, role);
            org.mockito.Mockito.clearInvocations(repo);
        }
        verify(repo, never()).setRole(anyLong(), anyString());
    }

    @Test
    void existingMemberRoleCannotBeChangedWhenAdding() {
        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "x@example.com", "REVIEWER", true));
        assertThatThrownBy(() -> service.addMember(MANAGER, "MANAGER", WS, ENGINEER, "ENGINEER"))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("không thể thay đổi");
        verify(repo, never()).setRole(anyLong(), anyString());
        verify(repo, never()).addMember(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void lockedUnknownOrExistingMembersAreRefused() {
        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "e@example.com", "EXPERIENCER", false));
        assertThatThrownBy(() -> service.addMember(MANAGER, "MANAGER", WS, ENGINEER, "ENGINEER")).hasMessageContaining("khoá");

        assertThatThrownBy(() -> service.addMember(MANAGER, "MANAGER", WS, 404L, "ENGINEER")).isInstanceOf(NotFoundException.class);

        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "e@example.com", "ENGINEER", true));
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        assertThatThrownBy(() -> service.addMember(MANAGER, "MANAGER", WS, ENGINEER, "ENGINEER")).hasMessageContaining("đã là thành viên");

        verify(repo, never()).setRole(anyLong(), anyString());
        verify(repo, never()).addMember(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void archivedWorkspaceMembershipIsFrozen() {
        when(repo.find(WS)).thenReturn(workspace("ARCHIVED"));
        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "e@example.com", "EXPERIENCER", true));
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);

        assertThatThrownBy(() -> service.addMember(MANAGER, "MANAGER", WS, ENGINEER, "ENGINEER")).hasMessageContaining("lưu trữ");
        assertThatThrownBy(() -> service.removeMember(MANAGER, "MANAGER", WS, ENGINEER)).hasMessageContaining("lưu trữ");
        // Vẫn xem được workspace đã lưu trữ.
        assertThat(service.members(MANAGER, WS)).isEmpty();
    }

    // ------------------------------------------------------------------ M5: bớt

    @Test
    void removingAMemberReportsTheProjectsTheyLeaveAndUnassignsTheirOpenTasks() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        when(repo.ownedProjectNames(WS, ENGINEER)).thenReturn(List.of());
        when(repo.projectMembershipCount(WS, ENGINEER)).thenReturn(2);
        when(repo.unassignOpenTasks(WS, ENGINEER)).thenReturn(3);

        RemoveMemberResult result = service.removeMember(MANAGER, "MANAGER", WS, ENGINEER);

        assertThat(result.removedProjectMemberships()).isEqualTo(2);
        assertThat(result.unassignedTasks()).isEqualTo(3);
        assertThat(result.roleReverted()).as("role do Admin cấp (granted_role NULL) giữ nguyên").isFalse();
        verify(repo).unassignOpenTasks(WS, ENGINEER);
        verify(repo).removeMember(WS, ENGINEER);
        verify(chat).disconnect(WS, ENGINEER);
        verify(repo, never()).setRole(anyLong(), anyString());
        verify(notifications).notify(eq(ENGINEER), eq(MANAGER),
                eq(WS), eq("SYSTEM"), anyString(),
                contains("3 task"), eq("WORKSPACE"), eq(WS));
    }

    @Test
    void leavingTheLastWorkspaceTurnsAGrantedRoleBackIntoExperiencer() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        when(repo.ownedProjectNames(WS, ENGINEER)).thenReturn(List.of());
        when(repo.grantedRole(WS, ENGINEER)).thenReturn("REVIEWER");
        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "e@example.com", "REVIEWER", true));
        when(repo.workspaceCount(ENGINEER)).thenReturn(0);

        assertThat(service.removeMember(MANAGER, "MANAGER", WS, ENGINEER).roleReverted()).isTrue();

        InOrder order = inOrder(repo);
        order.verify(repo).grantedRole(WS, ENGINEER);
        order.verify(repo).removeMember(WS, ENGINEER);
        order.verify(repo).setRole(ENGINEER, "EXPERIENCER");
        verify(notifications).notify(eq(ENGINEER), eq(MANAGER), eq(WS), eq("SYSTEM"), anyString(),
                contains("Experiencer"), eq("WORKSPACE"), eq(WS));
    }

    @Test
    void aGrantedRoleIsKeptWhileStillInAnotherWorkspaceOrAfterAdminChangedIt() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        when(repo.ownedProjectNames(WS, ENGINEER)).thenReturn(List.of());
        when(repo.grantedRole(WS, ENGINEER)).thenReturn("ENGINEER");

        // Còn ở workspace khác.
        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "e@example.com", "ENGINEER", true));
        when(repo.workspaceCount(ENGINEER)).thenReturn(1);
        assertThat(service.removeMember(MANAGER, "MANAGER", WS, ENGINEER).roleReverted()).isFalse();

        // Admin đã đổi role khác sau khi thêm: không ghi đè quyết định của Admin.
        when(repo.workspaceCount(ENGINEER)).thenReturn(0);
        when(repo.findUser(ENGINEER)).thenReturn(new UserAccount(ENGINEER, "e@example.com", "MANAGER", true));
        assertThat(service.removeMember(MANAGER, "MANAGER", WS, ENGINEER).roleReverted()).isFalse();

        verify(repo, never()).setRole(anyLong(), anyString());
    }

    @Test
    void projectOwnersCannotBeRemovedYet() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        when(repo.ownedProjectNames(WS, ENGINEER)).thenReturn(List.of("VF8 AEB MVP"));

        assertThatThrownBy(() -> service.removeMember(MANAGER, "MANAGER", WS, ENGINEER))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("VF8 AEB MVP");
        verify(repo, never()).removeMember(anyLong(), anyLong());
        verify(repo, never()).unassignOpenTasks(anyLong(), anyLong());
    }

    @Test
    void removingSomeoneWhoIsNotAMemberIsNotFound() {
        assertThatThrownBy(() -> service.removeMember(MANAGER, "MANAGER", WS, ENGINEER)).isInstanceOf(NotFoundException.class);
        verify(repo, never()).removeMember(anyLong(), anyLong());
    }

    // ------------------------------------------------------------------ hồ sơ thành viên (ADR-074)

    private static Row profileRow() {
        Map<String, Object> m = new HashMap<>();
        m.put("user_id", ENGINEER); m.put("full_name", "Kỹ Sư Một"); m.put("email", "e@example.com"); m.put("role", "ENGINEER");
        m.put("is_active", true); m.put("phone_number", "0900000001"); m.put("gender", "FEMALE"); m.put("bio", "AEB");
        m.put("avatar_url", null); m.put("last_login_at", null); m.put("account_created_at", LocalDateTime.now());
        m.put("joined_at", LocalDateTime.now()); m.put("added_by_id", MANAGER); m.put("added_by_name", "Quản Lý"); m.put("added_by_email", "m@example.com");
        return new Row(m);
    }

    @Test
    void managerOfWorkspaceSeesMemberProfileWithWorkInWorkspace() {
        when(repo.memberProfile(WS, ENGINEER)).thenReturn(profileRow());
        when(repo.memberProjects(WS, ENGINEER)).thenReturn(List.of(new Row(Map.of("id", 3L, "name", "Đêm", "status", "ACTIVE", "owner", true))));
        when(repo.memberTaskCounts(WS, ENGINEER)).thenReturn(List.of(new Row(Map.of("status", "IN_PROGRESS", "n", 2L))));
        when(repo.memberRecentTasks(WS, ENGINEER, 10)).thenReturn(List.of());
        when(repo.memberReportCounts(WS, ENGINEER)).thenReturn(List.of(new Row(Map.of("status", "APPROVED", "n", 1L))));

        MemberProfile p = service.memberProfile(MANAGER, "MANAGER", WS, ENGINEER);

        assertThat(p.email()).isEqualTo("e@example.com");
        assertThat(p.phoneNumber()).isEqualTo("0900000001");
        assertThat(p.addedBy().id()).isEqualTo(MANAGER);
        assertThat(p.projects()).singleElement().satisfies(pr -> assertThat(pr.owner()).isTrue());
        assertThat(p.taskCounts()).containsEntry("IN_PROGRESS", 2).containsEntry("TODO", 0).containsEntry("DONE", 0);
        assertThat(p.reportCounts()).containsEntry("APPROVED", 1).containsEntry("SUBMITTED", 0);
    }

    @Test
    void adminMaySeeMemberProfile() {
        when(repo.memberProfile(WS, ENGINEER)).thenReturn(profileRow());
        assertThat(service.memberProfile(99L, "ADMIN", WS, ENGINEER).userId()).isEqualTo(ENGINEER);
    }

    @Test
    void otherManagerAndPlainMembersGetNotFoundForMemberProfile() {
        when(repo.memberProfile(WS, ENGINEER)).thenReturn(profileRow());
        assertThatThrownBy(() -> service.memberProfile(OTHER_MANAGER, "MANAGER", WS, ENGINEER)).isInstanceOf(NotFoundException.class);
        // Thành viên cùng workspace không xem hồ sơ người khác (chỉ danh sách thành viên).
        assertThatThrownBy(() -> service.memberProfile(21L, "ENGINEER", WS, ENGINEER)).isInstanceOf(NotFoundException.class);
        verify(repo, never()).memberProfile(anyLong(), anyLong());
    }

    @Test
    void personOutsideWorkspaceIsNotFound() {
        when(repo.memberProfile(WS, 77L)).thenReturn(null);
        assertThatThrownBy(() -> service.memberProfile(MANAGER, "MANAGER", WS, 77L)).isInstanceOf(NotFoundException.class);
        verify(repo, never()).memberProjects(anyLong(), anyLong());
    }

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};

    @Test
    void chatAttachmentStoresAllowedFileWithServerSideTypeAndPushesIt() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        when(repo.insertMessage(WS, ENGINEER, "Ảnh va chạm", null)).thenReturn(80L);
        when(repo.insertAttachment(eq(80L), eq(WS), eq("crash.png"), eq("image/png"), any())).thenReturn(5L);

        var sent = service.sendAttachment(ENGINEER, WS, "C:\\fakepath\\crash.png", PNG, " Ảnh va chạm ", null);

        org.assertj.core.api.Assertions.assertThat(sent.attachment().image()).isTrue();
        org.assertj.core.api.Assertions.assertThat(sent.attachment().fileName()).isEqualTo("crash.png");
        verify(chat).publish(org.mockito.ArgumentMatchers.argThat(m -> m.id() == 80L && m.attachment() != null && m.attachment().id() == 5L));
    }

    @Test
    void chatAttachmentRejectsOutsidersBadTypesFakeImagesEmptyAndOversizedFiles() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        assertThatThrownBy(() -> service.sendAttachment(1L, WS, "a.png", PNG, "", null)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.sendAttachment(ENGINEER, WS, "virus.exe", new byte[]{1}, "", null)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.sendAttachment(ENGINEER, WS, "page.svg", new byte[]{1}, "", null)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.sendAttachment(ENGINEER, WS, "fake.png", "<html>".getBytes(), "", null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("định dạng ảnh");
        assertThatThrownBy(() -> service.sendAttachment(ENGINEER, WS, "empty.pdf", new byte[0], "", null)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.sendAttachment(ENGINEER, WS, "big.pdf", new byte[WorkspaceService.MAX_ATTACHMENT_BYTES + 1], "", null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("5 MB");
        verify(repo, never()).insertAttachment(anyLong(), anyLong(), any(), any(), any());
        verify(chat, never()).publish(any());
    }

    @Test
    void chatAttachmentContentIsOnlyReadableInsideItsWorkspace() {
        when(repo.isMember(WS, ENGINEER)).thenReturn(true);
        assertThatThrownBy(() -> service.attachmentContent(ENGINEER, WS, 3L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.attachmentContent(1L, WS, 3L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.listAttachments(1L, WS, 50)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void fileNamesDropPathsAndUnsafeCharacters() {
        org.assertj.core.api.Assertions.assertThat(WorkspaceService.cleanFileName("../../etc/pa\"ss<.txt")).isEqualTo("pa_ss_.txt");
        org.assertj.core.api.Assertions.assertThat(WorkspaceService.cleanFileName("  ")).isEqualTo("file");
        org.assertj.core.api.Assertions.assertThat(WorkspaceService.extension("Báo cáo.PDF")).isEqualTo("pdf");
    }
}
