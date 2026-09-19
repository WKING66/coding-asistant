<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

const form = reactive({ email: '', password: '' })
const submitting = ref(false)
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

async function submit() {
  submitting.value = true
  try {
    await auth.login(form.email, form.password)
    await router.replace(String(route.query.redirect ?? '/chat'))
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '登录失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="flex min-h-screen items-center justify-center bg-[var(--app-bg)] px-6">
    <section class="w-full max-w-sm">
      <h1 class="text-center text-3xl font-semibold tracking-tight">欢迎回来</h1>
      <p class="mt-2 text-center text-sm text-[var(--app-muted)]">登录 AI 编程助手</p>

      <el-form class="mt-8" label-position="top" @submit.prevent="submit">
        <el-form-item label="邮箱">
          <el-input v-model="form.email" type="email" size="large" autocomplete="email" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            size="large"
            show-password
            autocomplete="current-password"
          />
        </el-form-item>
        <el-button class="mt-2 w-full" type="primary" size="large" native-type="submit" :loading="submitting">
          登录
        </el-button>
      </el-form>

      <p class="mt-6 text-center text-sm text-[var(--app-muted)]">
        还没有账号？
        <router-link class="text-[var(--app-accent)] hover:underline" to="/register">邮箱注册</router-link>
      </p>
    </section>
  </main>
</template>
