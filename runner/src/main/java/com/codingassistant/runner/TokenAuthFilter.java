package com.codingassistant.runner;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 共享令牌校验：{@code /run} 与 {@code /config} 必须带 X-Runner-Token，{@code /health} 免鉴权。
 *
 * 令牌只从环境变量 RUNNER_TOKEN 注入，不落配置文件；用常量时间比较，避免通过响应时间猜令牌。
 * 同时在过滤器里挡一次请求体过大：调用方（后端）总是带 Content-Length，能在读入前就拒绝。
 */
@Component
public class TokenAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TokenAuthFilter.class);
    private static final String TOKEN_HEADER = "X-Runner-Token";

    private final byte[] expectedToken;
    private final int maxRequestBytes;

    public TokenAuthFilter(@Value("${RUNNER_TOKEN:}") String token, RunnerSettings settings) {
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("RUNNER_TOKEN 未设置：拒绝以无鉴权状态启动");
        }
        this.expectedToken = token.trim().getBytes(StandardCharsets.UTF_8);
        this.maxRequestBytes = settings.maxRequestBytes();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!requiresToken(request)) {
            chain.doFilter(request, response);
            return;
        }

        String provided = request.getHeader(TOKEN_HEADER);
        if (provided == null
                || !MessageDigest.isEqual(provided.trim().getBytes(StandardCharsets.UTF_8), expectedToken)) {
            log.info("{} {} -> 401", request.getMethod(), request.getRequestURI());
            respond(response, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized");
            return;
        }
        if (request.getContentLengthLong() > maxRequestBytes) {
            respond(response, HttpServletResponse.SC_BAD_REQUEST, "请求内容超过限制");
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean requiresToken(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        String path = request.getRequestURI();
        return "/run".equals(path) || "/config".equals(path);
    }

    private void respond(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json; charset=utf-8");
        // 响应体保持历史形状 {"message":"..."}，后端只按状态码分支，但保持一致更安全。
        response.getWriter().write("{\"message\":\"" + message + "\"}");
    }
}