package com.codingassistant.auth;

import com.codingassistant.common.ApiException;
import com.codingassistant.user.AppUser;
import com.codingassistant.user.mapper.AppUserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private AppUserMapper userMapper;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ObjectProvider<JavaMailSender> mailSenderProvider;

    @Test
    void rejectsUnknownAccountWithoutRevealingWhichCredentialFailed() {
        when(userMapper.selectOne(any())).thenReturn(null);
        AuthService service = new AuthService(userMapper, new PasswordHasher(), redis, mailSenderProvider);

        assertThatThrownBy(() -> service.login("USER@Example.com", "wrong-password"))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo(1003);
                    assertThat(exception.getMessage()).isEqualTo("邮箱或密码错误");
                });
    }

    @Test
    void rejectsDisabledAccount() {
        PasswordHasher passwordHasher = new PasswordHasher();
        AppUser user = new AppUser();
        user.setPasswordHash(passwordHasher.hash("correct-horse"));
        user.setStatus("DISABLED");
        when(userMapper.selectOne(any())).thenReturn(user);
        AuthService service = new AuthService(userMapper, passwordHasher, redis, mailSenderProvider);

        assertThatThrownBy(() -> service.login("user@example.com", "correct-horse"))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo(1004));
    }
}
