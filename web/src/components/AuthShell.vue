<script setup lang="ts">
defineProps<{ title: string; subtitle: string }>()
</script>

<template>
  <main class="grid min-h-screen bg-[var(--app-bg)] lg:grid-cols-[1.05fr_1fr]">
    <section class="relative hidden overflow-hidden bg-zinc-950 px-12 py-10 text-white lg:flex lg:flex-col">
      <div class="absolute -left-32 top-1/3 h-80 w-80 rounded-full bg-blue-600/25 blur-3xl" />
      <div class="absolute -right-24 bottom-0 h-72 w-72 rounded-full bg-violet-600/20 blur-3xl" />
      <router-link class="relative flex items-center gap-3 font-semibold" to="/">
        <span class="grid h-9 w-9 place-items-center rounded-xl bg-white text-zinc-950">&gt;_</span>
        AI 编程助手
      </router-link>
      <div class="relative my-auto max-w-xl">
        <p class="mb-5 text-sm font-medium tracking-[0.2em] text-blue-300">CODE · EXPLAIN · RUN</p>
        <h2 class="text-5xl font-semibold leading-tight tracking-tight">从一个问题，<br>到可以运行的代码。</h2>
        <p class="mt-6 max-w-lg text-base leading-7 text-zinc-400">流式对话、语法高亮和安全沙箱运行集中在同一个清爽工作区。</p>
        <div class="mt-10 rounded-2xl border border-white/10 bg-white/5 p-5 font-mono text-sm shadow-2xl backdrop-blur">
          <div class="mb-4 flex gap-1.5"><i class="h-2.5 w-2.5 rounded-full bg-red-400" /><i class="h-2.5 w-2.5 rounded-full bg-amber-400" /><i class="h-2.5 w-2.5 rounded-full bg-green-400" /></div>
          <p><span class="text-violet-300">public static void</span> <span class="text-blue-300">main</span>() {</p>
          <p class="pl-5 text-zinc-300">assistant.stream(<span class="text-green-300">"Hello, developer"</span>);</p>
          <p>}</p>
        </div>
      </div>
      <p class="relative text-xs text-zinc-600">AI 生成内容可能有误，请检查关键代码。</p>
    </section>

    <section class="flex items-center justify-center px-5 py-10 sm:px-10">
      <div class="w-full max-w-md">
        <router-link class="mb-10 flex items-center justify-center gap-2 font-semibold lg:hidden" to="/">
          <span class="grid h-8 w-8 place-items-center rounded-lg bg-zinc-900 text-sm text-white dark:bg-white dark:text-zinc-900">&gt;_</span>
          AI 编程助手
        </router-link>
        <div class="rounded-3xl border border-[var(--app-border)] bg-[var(--app-surface)] p-6 shadow-sm sm:p-9">
          <h1 class="text-3xl font-semibold tracking-tight">{{ title }}</h1>
          <p class="mt-2 text-sm leading-6 text-[var(--app-muted)]">{{ subtitle }}</p>
          <div class="mt-8"><slot /></div>
          <slot name="footer" />
        </div>
      </div>
    </section>
  </main>
</template>
