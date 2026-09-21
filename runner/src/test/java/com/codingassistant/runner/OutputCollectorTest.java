package com.codingassistant.runner;

import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.StreamType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutputCollectorTest {

    private static Frame stdout(String text) {
        return new Frame(StreamType.STDOUT, text.getBytes(StandardCharsets.UTF_8));
    }

    private static Frame stderr(String text) {
        return new Frame(StreamType.STDERR, text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void 分开收集标准输出与标准错误() {
        OutputCollector collector = new OutputCollector(1024, () -> {
        });

        collector.onNext(stdout("out"));
        collector.onNext(stderr("err"));
        collector.onNext(stdout("put"));

        assertEquals("output", collector.stdout());
        assertEquals("err", collector.stderr());
        assertFalse(collector.limited());
    }

    @Test
    void 超过上限时截断并只通知一次() {
        AtomicInteger kills = new AtomicInteger();
        OutputCollector collector = new OutputCollector(4, kills::incrementAndGet);

        collector.onNext(stdout("abcdefgh"));
        collector.onNext(stdout("more"));

        assertTrue(collector.limited());
        assertEquals("abcd", collector.stdout());
        assertEquals(1, kills.get());
    }

    @Test
    void 多字节字符被完整解码() {
        OutputCollector collector = new OutputCollector(1024, () -> {
        });

        collector.onNext(stdout("中文"));

        assertEquals("中文", collector.stdout());
        assertFalse(collector.limited());
    }
}
