package com.codingassistant.auth;

import org.mindrot.jbcrypt.BCrypt;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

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
        int bytes = password == null ? 0 : password.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 8 || bytes > MAX_BCRYPT_BYTES) {
            throw new IllegalArgumentException("密码长度必须为 8 至 72 个字节");
        }
    }
}
