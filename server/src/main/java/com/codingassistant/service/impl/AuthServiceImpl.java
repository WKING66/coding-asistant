package com.codingassistant.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.codingassistant.common.ApiException;
import com.codingassistant.entity.AppUser;
import com.codingassistant.mapper.AppUserMapper;
import com.codingassistant.service.AuthService;
import com.codingassistant.service.AuthService.CurrentUser;
import com.codingassistant.service.AuthService.LoginResult;
import com.codingassistant.util.PasswordHasher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;

import static com.codingassistant.common.BusinessConstants.ErrorCode.*;
import static com.codingassistant.common.BusinessConstants.RedisKey.*;
import static com.codingassistant.common.BusinessConstants.UserRole.USER;
import static com.codingassistant.common.BusinessConstants.UserStatus.ACTIVE;

@Slf4j
@Service
public class AuthServiceImpl implements AuthService {

    // 邮箱冷却用于防重复发送，IP 窗口用于限制批量撞库；两层限制不能互相替代。
    private static final Duration CODE_TTL = Duration.ofMinutes(5);
    private static final Duration SEND_COOLDOWN = Duration.ofSeconds(60);
    private static final Duration IP_WINDOW = Duration.ofMinutes(10);
    private static final int IP_SEND_LIMIT = 10;
    private static final int VERIFY_ATTEMPT_LIMIT = 5;

    private final AppUserMapper userMapper;
    private final PasswordHasher passwordHasher;
    private final StringRedisTemplate redis;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${spring.mail.username:}")
    private String mailFrom;

    public AuthServiceImpl(AppUserMapper userMapper,
                       PasswordHasher passwordHasher,
                       StringRedisTemplate redis,
                       ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.userMapper = userMapper;
        this.passwordHasher = passwordHasher;
        this.redis = redis;
        this.mailSenderProvider = mailSenderProvider;
    }

    @Override
    public void sendRegistrationCode(String rawEmail, String sourceIp) {
        String email = normalizeEmail(rawEmail);
        if (findByEmail(email) != null) {
            throw new ApiException(USER_EXISTS, HttpStatus.CONFLICT, "该邮箱已注册");
        }

        enforceIpLimit(sourceIp);
        String cooldownKey = REGISTER_COOLDOWN + email;
        Boolean allowed = redis.opsForValue().setIfAbsent(cooldownKey, "1", SEND_COOLDOWN);
        if (!Boolean.TRUE.equals(allowed)) {
            throw new ApiException(RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS, "验证码发送过于频繁");
        }

        String code = "%06d".formatted(secureRandom.nextInt(1_000_000));
        String codeKey = REGISTER_CODE + email;
        redis.opsForValue().set(codeKey, code, CODE_TTL);

        try {
            sendCodeEmail(email, code);
        } catch (RuntimeException exception) {
            // 邮件未发出时撤销验证码和冷却键，允许用户修复配置后立即重试。
            redis.delete(codeKey);
            redis.delete(cooldownKey);
            log.error("Failed to send registration code to {}", email, exception);
            throw new ApiException(MAIL_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE, "邮件服务暂不可用");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public LoginResult register(String rawEmail, String password, String code) {
        String email = normalizeEmail(rawEmail);
        validatePassword(password);
        verifyRegistrationCode(email, code);

        AppUser user = new AppUser();
        user.setEmail(email);
        user.setPasswordHash(passwordHasher.hash(password));
        user.setRole(USER);
        user.setStatus(ACTIVE);
        user.setMustChangePassword(false);

        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException exception) {
            throw new ApiException(USER_EXISTS, HttpStatus.CONFLICT, "该邮箱已注册");
        }

        redis.delete(REGISTER_CODE + email);
        redis.delete(REGISTER_ATTEMPTS + email);
        return startSession(user);
    }

    @Override
    public LoginResult login(String rawEmail, String password) {
        AppUser user = findByEmail(normalizeEmail(rawEmail));
        // 未注册邮箱与密码错误返回同一消息，避免接口泄露账号是否存在。
        if (user == null || !passwordHasher.matches(password, user.getPasswordHash())) {
            throw new ApiException(INVALID_CREDENTIALS, HttpStatus.UNAUTHORIZED, "邮箱或密码错误");
        }
        if (!ACTIVE.equals(user.getStatus())) {
            throw new ApiException(USER_DISABLED, HttpStatus.FORBIDDEN, "账号已被禁用");
        }
        return startSession(user);
    }

    @Override
    public CurrentUser currentUser() {
        AppUser user = userMapper.selectById(StpUtil.getLoginIdAsLong());
        if (user == null) {
            StpUtil.logout();
            throw new ApiException(UNAUTHORIZED, HttpStatus.UNAUTHORIZED, "登录状态无效");
        }
        return CurrentUser.from(user);
    }

    @Override
    public CurrentUser changePassword(String currentPassword, String newPassword) {
        AppUser user = userMapper.selectById(StpUtil.getLoginIdAsLong());
        if (user == null || !passwordHasher.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(INVALID_CREDENTIALS, HttpStatus.BAD_REQUEST, "当前密码错误");
        }
        validatePassword(newPassword);
        if (passwordHasher.matches(newPassword, user.getPasswordHash())) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "新密码不能与当前密码相同");
        }
        user.setPasswordHash(passwordHasher.hash(newPassword));
        user.setMustChangePassword(false);
        userMapper.updateById(user);
        return CurrentUser.from(user);
    }

    @Override
    public String role(long userId) {
        AppUser user = userMapper.selectById(userId);
        return user == null ? null : user.getRole();
    }

    private LoginResult startSession(AppUser user) {
        StpUtil.login(user.getId());
        return new LoginResult(StpUtil.getTokenValue(), CurrentUser.from(user));
    }

    private AppUser findByEmail(String email) {
        return userMapper.selectOne(new LambdaQueryWrapper<AppUser>().eq(AppUser::getEmail, email));
    }

    private void verifyRegistrationCode(String email, String submittedCode) {
        String codeKey = REGISTER_CODE + email;
        String expectedCode = redis.opsForValue().get(codeKey);
        if (expectedCode != null && expectedCode.equals(submittedCode)) {
            return;
        }

        String attemptsKey = REGISTER_ATTEMPTS + email;
        Long attempts = redis.opsForValue().increment(attemptsKey);
        // Redis 3.2 不支持原子 INCR+EXPIRE，这里仅在首次计数时补过期时间。
        if (attempts != null && attempts == 1) {
            redis.expire(attemptsKey, CODE_TTL);
        }
        if (attempts != null && attempts >= VERIFY_ATTEMPT_LIMIT) {
            // 达到上限后删除验证码，即使攻击者随后猜中也必须重新发送。
            redis.delete(codeKey);
        }
        throw new ApiException(VERIFICATION_CODE_INVALID, HttpStatus.BAD_REQUEST, "验证码无效或已过期");
    }

    private void enforceIpLimit(String sourceIp) {
        String key = REGISTER_IP + sourceIp;
        Long count = redis.opsForValue().increment(key);
        // 固定窗口从第一次请求开始计时；首版无需为低频验证码请求引入 Lua 脚本。
        if (count != null && count == 1) {
            redis.expire(key, IP_WINDOW);
        }
        if (count != null && count > IP_SEND_LIMIT) {
            throw new ApiException(RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS, "当前网络请求验证码次数过多");
        }
    }

    private void sendCodeEmail(String email, String code) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            throw new IllegalStateException("mail sender is not configured");
        }
        SimpleMailMessage message = new SimpleMailMessage();
        if (!mailFrom.isBlank()) {
            message.setFrom(mailFrom);
        }
        message.setTo(email);
        message.setSubject("AI 编程助手注册验证码");
        message.setText("你的注册验证码是：%s，5 分钟内有效。请勿转发给他人。".formatted(code));
        mailSender.send(message);
    }

    private void validatePassword(String password) {
        try {
            passwordHasher.validate(password);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

}
