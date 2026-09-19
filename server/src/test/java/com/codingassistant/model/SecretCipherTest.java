package com.codingassistant.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecretCipherTest {
    @Test
    void encryptsWithRandomIvAndDecrypts() {
        SecretCipher cipher = new SecretCipher("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        String first = cipher.encrypt("secret-value");
        String second = cipher.encrypt("secret-value");

        assertThat(first).isNotEqualTo(second);
        assertThat(cipher.decrypt(first)).isEqualTo("secret-value");
    }
}
