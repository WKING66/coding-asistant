package com.codingassistant.runner;

/**
 * 一次代码执行的结果。字段与后端 CodeRunnerClient.RunnerResult 一一对应。
 *
 * @param stdout        标准输出（最多 limit.maxOutputBytes 字节，按 UTF-8 解码）
 * @param stderr        标准错误（与 stdout 合计上限相同）
 * @param exitCode      退出码；超时被强杀时为 null
 * @param durationMs    从创建容器到结束的耗时
 * @param timedOut      是否触发时间上限
 * @param outputLimited 是否触发输出上限
 */
public record ExecutionResult(String stdout, String stderr, Integer exitCode, long durationMs,
                              boolean timedOut, boolean outputLimited) {
}
