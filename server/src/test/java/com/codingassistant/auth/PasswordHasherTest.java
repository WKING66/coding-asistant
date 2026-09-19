package com.codingassistant.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordHasherTest {

    private final PasswordHasher passwordHasher = new PasswordHasher();

    @Test
    void hashesAndChecksPassword() {
        String hash = passwordHasher.hash("correct-horse");

        assertThat(hash).startsWith("$2a$12$");
        assertThat(passwordHasher.matches("correct-horse", hash)).isTrue();
        assertThat(passwordHasher.matches("wrong-password", hash)).isFalse();
        assertThat(passwordHasher.matches("correct-horse", "not-a-bcrypt-hash")).isFalse();
    }

    @Test
    void rejectsPasswordOutsideBcryptLimit() {
        assertThatThrownBy(() -> passwordHasher.hash("short"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> passwordHasher.hash("密".repeat(25)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
