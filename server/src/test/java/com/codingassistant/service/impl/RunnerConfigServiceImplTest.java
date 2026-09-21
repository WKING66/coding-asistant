package com.codingassistant.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.codingassistant.common.ApiException;
import com.codingassistant.entity.SystemConfig;
import com.codingassistant.mapper.SystemConfigMapper;
import com.codingassistant.service.RunnerConfigService;
import com.codingassistant.service.RunnerConfigService.ExecutionConfig;
import com.codingassistant.service.RunnerConfigService.Language;
import com.codingassistant.service.RunnerConfigService.Limits;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RunnerConfigServiceImplTest {

    private static final String KEY = "runner.execution";

    private final SystemConfigMapper configMapper = mock(SystemConfigMapper.class);
    private final RunnerConfigServiceImpl service = new RunnerConfigServiceImpl(configMapper);

    private static ExecutionConfig config(Limits limits, String imagePolicy, List<Language> languages) {
        return new ExecutionConfig(limits, imagePolicy, languages, null);
    }

    private static Limits limits(long timeoutSeconds, int maxConcurrent) {
        return new Limits(timeoutSeconds, 2048, maxConcurrent, 1.0, 128L, 32L, 16L, "");
    }

    private static List<Language> pythonOnly() {
        return List.of(new Language("python", "python:3.13-alpine", "",
                "printf %s \"$RUNNER_SOURCE\" | python -", List.of("py")));
    }

    private static ExecutionConfig validConfig() {
        return config(limits(5L, 3), "none", pythonOnly());
    }

    private static long revisionOf(String json) {
        Matcher matcher = Pattern.compile("\"revision\":(\\d+)").matcher(json);
        assertThat(matcher.find()).as("保存的 JSON 里应当带修订号").isTrue();
        return Long.parseLong(matcher.group(1));
    }

    private static SystemConfig rowOf(String json) {
        SystemConfig row = new SystemConfig();
        row.setConfigKey(KEY);
        row.setConfigValue(json);
        return row;
    }

    @Test
    void 数据库没有记录时返回内置默认值() {
        RunnerConfigService.ConfigView view = service.view();

        assertThat(view.fromDatabase()).isFalse();
        assertThat(view.config().limits().executionTimeoutSeconds()).isEqualTo(12L);
        assertThat(view.config().limits().maxConcurrent()).isEqualTo(2);
        assertThat(view.config().imagePolicy()).isEqualTo("check");
        assertThat(view.config().languages()).extracting(Language::id)
                .containsExactlyInAnyOrder("java", "javascript", "python");
        // 默认配置也要带修订号，否则运行器会把它当旧版本丢弃。
        assertThat(service.read().revision()).isNotNull().isPositive();
    }

    @Test
    void 保存后写入数据库并可读回() {
        ArgumentCaptor<SystemConfig> captor = ArgumentCaptor.forClass(SystemConfig.class);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            service.save(validConfig());
        }

        verify(configMapper).insert(captor.capture());
        SystemConfig saved = captor.getValue();
        assertThat(saved.getConfigKey()).isEqualTo(KEY);
        assertThat(saved.getUpdatedBy()).isEqualTo(7L);
        assertThat(saved.getConfigValue())
                .contains("\"maxConcurrent\":3")
                .contains("\"imagePolicy\":\"none\"")
                .contains("\"revision\":");

        // 再把保存下来的 JSON 当作库里的记录读回，验证读写闭环。
        when(configMapper.selectById(KEY)).thenReturn(saved);
        ExecutionConfig read = service.read();
        assertThat(read.limits().executionTimeoutSeconds()).isEqualTo(5L);
        assertThat(read.limits().cpuCores()).isEqualTo(1.0);
        assertThat(read.imagePolicy()).isEqualTo("none");
        assertThat(read.languages()).extracting(Language::id).containsExactly("python");
        assertThat(read.languages().get(0).aliases()).containsExactly("py");
        assertThat(read.languages().get(0).command()).contains("python -");
        assertThat(read.revision()).isEqualTo(revisionOf(saved.getConfigValue()));
    }

    @Test
    void 修订号单调递增() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(1L);
            service.save(validConfig());
        }
        ArgumentCaptor<SystemConfig> first = ArgumentCaptor.forClass(SystemConfig.class);
        verify(configMapper).insert(first.capture());
        long firstRevision = revisionOf(first.getValue().getConfigValue());

        // 第二次保存时库里已有记录：修订号必须更大，否则运行器会把新配置当旧版本丢掉。
        when(configMapper.selectById(KEY)).thenReturn(rowOf(first.getValue().getConfigValue()));
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(1L);
            service.save(validConfig());
        }
        ArgumentCaptor<SystemConfig> second = ArgumentCaptor.forClass(SystemConfig.class);
        verify(configMapper).updateById(second.capture());

        assertThat(revisionOf(second.getValue().getConfigValue())).isGreaterThan(firstRevision);
    }

    @Test
    void 没有修订号的旧记录用数据库更新时间补齐() {
        SystemConfig legacy = rowOf("{\"limits\":{\"executionTimeoutSeconds\":9,\"maxOutputBytes\":2048,"
                + "\"maxConcurrent\":2,\"cpuCores\":1.0,\"memoryMb\":128,\"pids\":32,\"tmpfsSizeMb\":16,\"runtime\":\"\"},"
                + "\"imagePolicy\":\"none\",\"languages\":[{\"id\":\"python\",\"image\":\"python:3.13-alpine\","
                + "\"file\":\"\",\"command\":\"python -\",\"aliases\":[\"py\"]}]}");
        legacy.setUpdatedAt(java.time.LocalDateTime.of(2026, 9, 21, 13, 30));
        when(configMapper.selectById(KEY)).thenReturn(legacy);

        ExecutionConfig read = service.read();

        assertThat(read.limits().executionTimeoutSeconds()).isEqualTo(9L);
        assertThat(read.revision()).isPositive();
    }

    @Test
    void 已存在记录时走更新而不是插入() {
        when(configMapper.selectById(KEY)).thenReturn(new SystemConfig());

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(1L);
            service.save(validConfig());
        }

        verify(configMapper).updateById(any(SystemConfig.class));
    }

    @Test
    void 非法配置在保存时被拒绝() {
        assertThatThrownBy(() -> service.save(config(limits(0L, 3), "none", pythonOnly())))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("超时");

        assertThatThrownBy(() -> service.save(config(limits(5L, 999), "none", pythonOnly())))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("并发上限");

        assertThatThrownBy(() -> service.save(config(limits(5L, 3), "sometimes", pythonOnly())))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("镜像策略");

        assertThatThrownBy(() -> service.save(config(limits(5L, 3), "none",
                List.of(new Language("java!", "image", "", "javac {source}", List.of())))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("语言名");

        assertThatThrownBy(() -> service.save(config(limits(5L, 3), "none",
                List.of(new Language("python", "image", "", "python -", List.of("python"))))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("重复");

        // 命令用到 {source} 却没配文件名：必须在保存时就拦住，否则运行器会整包拒绝、静默回到旧配置。
        assertThatThrownBy(() -> service.save(config(limits(5L, 3), "none",
                List.of(new Language("java", "image", "", "javac {source}", List.of())))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("文件名");
    }

    @Test
    void 库里的内容损坏时回退默认值并允许重新保存() {
        when(configMapper.selectById(KEY)).thenReturn(rowOf("{ not json"));

        assertThat(service.read().limits().executionTimeoutSeconds()).isEqualTo(12L);
        assertThat(service.view().fromDatabase()).isFalse();
    }
}
