package com.codingassistant.runner;

import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.StreamType;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * 收集容器日志并把 stdout / stderr 分开，同时执行输出上限。
 *
 * 先按字节截断、最后统一解码，避免一个 UTF-8 字符跨帧时被解成乱码。
 * 触到上限时回调一次杀容器，避免输出炸弹继续占用机器。
 */
final class OutputCollector extends ResultCallback.Adapter<Frame> {

    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();
    private final int maxBytes;
    private final Runnable onLimitExceeded;
    private boolean limited;
    private boolean limitNotified;

    OutputCollector(int maxBytes, Runnable onLimitExceeded) {
        this.maxBytes = maxBytes;
        this.onLimitExceeded = onLimitExceeded;
    }

    @Override
    public void onNext(Frame frame) {
        byte[] payload = frame.getPayload();
        if (payload == null || payload.length == 0) {
            return;
        }
        ByteArrayOutputStream target = frame.getStreamType() == StreamType.STDERR ? stderr : stdout;
        int remaining = Math.max(0, maxBytes - (stdout.size() + stderr.size()));
        target.write(payload, 0, Math.min(payload.length, remaining));
        if (payload.length > remaining) {
            markLimited();
        }
    }

    private void markLimited() {
        limited = true;
        if (!limitNotified) {
            limitNotified = true;
            onLimitExceeded.run();
        }
    }

    boolean limited() {
        return limited;
    }

    String stdout() {
        return stdout.toString(StandardCharsets.UTF_8);
    }

    String stderr() {
        return stderr.toString(StandardCharsets.UTF_8);
    }
}
