package com.codingassistant.service.impl;

import com.codingassistant.common.ApiException;
import com.codingassistant.entity.AppUser;
import com.codingassistant.mapper.AppUserMapper;
import com.codingassistant.util.PasswordHasher;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UserAdminServiceImplTest {

    private final AppUserMapper userMapper = mock(AppUserMapper.class);
    private final UserAdminServiceImpl service = new UserAdminServiceImpl(userMapper, new PasswordHasher());

    @Test
    void newAdminMustChangeInitialPassword() {
        com.codingassistant.service.UserAdminService.UserSummary admin = service.createAdmin(" Admin@Example.COM ", "correct-horse");

        assertThat(admin.email()).isEqualTo("admin@example.com");
        assertThat(admin.role()).isEqualTo("ADMIN");
        assertThat(admin.mustChangePassword()).isTrue();
    }

    @Test
    void administratorCannotBeDisabledThroughUserEndpoint() {
        AppUser admin = new AppUser();
        admin.setRole("ADMIN");
        when(userMapper.selectById(1L)).thenReturn(admin);

        assertThatThrownBy(() -> service.updateStatus(1L, "DISABLED"))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.getMessage()).contains("管理员状态"));
    }
}
