package com.codingassistant.common;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 兜底异常处理器的映射回归测试。
 *
 * 请求体解析失败和路径不存在原本都会落到 Exception 分支返回 500「服务暂时不可用」，
 * 调用方会误判成服务端故障；这两个用例锁住它们各自应有的 400 和 404。
 */
class GlobalExceptionHandlerTest {

    /** 故意用基本类型，模拟 {@code {"messageId": null}} 这种客户端传参错误。 */
    record Probe(long messageId) {
    }

    @RestController
    static class ProbeController {
        @PostMapping("/probe")
        ApiResponse<Void> probe(@RequestBody Probe body) {
            return ApiResponse.ok(null);
        }
    }

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void nullForPrimitiveFieldReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messageId\":null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(BusinessConstants.ErrorCode.VALIDATION))
                .andExpect(jsonPath("$.message").value("请求体格式不正确"));
    }

    @Test
    void malformedJsonReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(BusinessConstants.ErrorCode.VALIDATION));
    }

    @Test
    void unknownPathHandlerReturnsNotFoundEnvelope() {
        // standalone MockMvc 不会做静态资源解析，这里直接验证映射本身；
        // 处理器不使用异常对象，用 mock 可以避免依赖它的构造器签名。
        HttpServletRequest request = mock(HttpServletRequest.class);
        ResponseEntity<ApiResponse<Void>> response = new GlobalExceptionHandler()
                .handleNoResource(mock(NoResourceFoundException.class), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(BusinessConstants.ErrorCode.NOT_FOUND);
    }
}
