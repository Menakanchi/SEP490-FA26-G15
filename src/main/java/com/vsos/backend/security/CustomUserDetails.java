package com.vsos.backend.security;

import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.User;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.Collections;

@Getter
public class CustomUserDetails implements UserDetails {

    private final User user;
    /**
     * Vai trò dùng cho request này; null = vai trò hệ thống của tài khoản. Chỉ đặt bởi {@link PersonalProjectPersona}: Kỹ sư / Người duyệt
     * làm trong project cá nhân do chính mình tạo thì hành động như EXPERIENCER (ADR-075). Không ghi vào entity / DB.
     */
    private final RoleCode effectiveRole;

    public CustomUserDetails(User user) {
        this(user, null);
    }

    private CustomUserDetails(User user, RoleCode effectiveRole) {
        this.user = user;
        this.effectiveRole = effectiveRole;
    }

    /** Bản sao cho request đang làm trong project cá nhân của chính mình (ADR-075). */
    CustomUserDetails asPersonalProjectOwner() {
        return new CustomUserDetails(user, RoleCode.EXPERIENCER);
    }

    /** Vai trò hiệu lực của request: vai trò hệ thống, hoặc EXPERIENCER khi đang làm trong project cá nhân của mình. */
    public RoleCode roleCode() {
        if (effectiveRole != null) return effectiveRole;
        return user.getRole() == null ? null : user.getRole().getCode();
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        RoleCode role = roleCode();
        if (role != null) {
            return Collections.singletonList(new SimpleGrantedAuthority("ROLE_" + role.name()));
        }
        return Collections.emptyList();
    }

    @Override
    public String getPassword() {
        return user.getPasswordHash();
    }

    @Override
    public String getUsername() {
        return user.getEmail();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return Boolean.TRUE.equals(user.getIsActive());
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return Boolean.TRUE.equals(user.getIsActive());
    }
}
