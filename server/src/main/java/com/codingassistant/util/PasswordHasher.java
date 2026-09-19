package com.codingassistant.util;

import org.mindrot.jbcrypt.BCrypt;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** 统一处理 BCrypt 的字节长度限制、哈希和安全失败匹配。 */
@Component
public class PasswordHasher {

    private static final int MAX_BCRYPT_BYTES = 72;

    public String hash(String password) {
        validate(password);
        return BCrypt.hashpw(password, BCrypt.gensalt(12));
    }

    public boolean matches(String password, String hash) {
        if (password == null || hash == null) {
            return false;
        }
        try {
            return BCrypt.checkpw(password, hash);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public void validate(String password) {
        // BCrypt 只读取前 72 字节；按 UTF-8 字节校验可避免中文密码被静默截断。
        int bytes = password == null ? 0 : password.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 8 || bytes > MAX_BCRYPT_BYTES) {
            throw new IllegalArgumentException("密码长度必须为 8 至 72 个字节");
        }
    }
}
