package com.codingassistant.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SaTokenConfigTest {

    @Test
    void skipsRepeatedAuthenticationForAsyncSseDispatch() throws Exception {
        SaInterceptor delegate = mock(SaInterceptor.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getDispatcherType()).thenReturn(DispatcherType.ASYNC);

        boolean allowed = SaTokenConfig.skipAsyncDispatch(delegate).preHandle(request, response, new Object());

        assertThat(allowed).isTrue();
        verifyNoInteractions(delegate);
    }

    @Test
    void authenticatesInitialRequestDispatch() throws Exception {
        SaInterceptor delegate = mock(SaInterceptor.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        Object handler = new Object();
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(delegate.preHandle(request, response, handler)).thenReturn(true);

        boolean allowed = SaTokenConfig.skipAsyncDispatch(delegate).preHandle(request, response, handler);

        assertThat(allowed).isTrue();
        verify(delegate).preHandle(request, response, handler);
    }
}
