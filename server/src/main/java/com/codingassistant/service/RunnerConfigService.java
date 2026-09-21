package com.codingassistant.service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 代码运行配置：存数据库、由管理端页面维护、运行器定时拉取后即时生效，不需要重启。
 *
 * 边界划分：资源上限和语言表属于业务配置，可以动态调整；断网、只读根文件系统、
 * 丢弃 capabilities、非 root、禁止提权这些隔离不变量固定在运行器代码里，不在本配置范围内。
 *
 * 取值校验全部放在 {@link com.codingassistant.service.impl.RunnerConfigServiceImpl}：
 * 如果同时在记录上标注 Bean Validation，非法取值会先被它拦下并返回 1001 和通用消息，
 * 而不是这里统一的 4002 加字段级中文提示，前端拿到的报错会前后不一致。
 */
public interface RunnerConfigService {

    /** 单次执行的资源与时间上限。 */
    record Limits(
            /** 秒，1 到 3600。 */
            Long executionTimeoutSeconds,
            /** 字节，1024 到 16 MB。 */
            Integer maxOutputBytes,
            /** 同时运行的容器数，1 到 64。 */
            Integer maxConcurrent,
            /** CPU 核数，0.01 到 64。 */
            Double cpuCores,
            /** MB，16 到 65536。 */
            Long memoryMb,
            /** 进程/线程数，1 到 4096。 */
            Long pids,
            /** /w 与 /tmp 的容量（MB），1 到 4096。 */
            Long tmpfsSizeMb,
            /** 留空使用默认运行时；填 runsc 即切换到 gVisor。 */
            String runtime) {
    }

    /** 一种可运行语言。command 是容器内 sh -c 的命令模板，支持 {source} {file} {workDir} {className} {mainClass}。 */
    record Language(
            String id,
            String image,
            String file,
            String command,
            List<String> aliases) {
    }

    /**
     * 运行器实际执行的配置。字段名即运行器拉取/接收推送时的 JSON 字段名。
     *
     * revision 是服务端生成的单调递增修订号：运行器收到推送或拉到配置时，比本地旧的版本会被丢弃，
     * 避免乱序到达的旧配置把新配置改回去。管理端提交时这个字段会被忽略并按服务端规则重算。
     */
    record ExecutionConfig(
            Limits limits,
            String imagePolicy,
            List<Language> languages,
            Long revision) {
    }

    /** 管理端视图：配置内容 + 来源信息，便于界面提示“当前是默认值还是已保存的配置”。 */
    record ConfigView(ExecutionConfig config, boolean fromDatabase, LocalDateTime updatedAt) {
    }

    ConfigView view();

    ExecutionConfig read();

    ConfigView save(ExecutionConfig input);
}
