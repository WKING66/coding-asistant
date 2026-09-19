package com.codingassistant.controller;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SystemControllerTest {

    @Test
    void healthReportsApplicationStatus() {
        var response = new SystemController().health();

        assertThat(response.code()).isZero();
        assertThat(response.data()).containsEntry("status", "UP");
    }
}
