<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/auth'
import { setToken } from '@/api/http'

const form = reactive({ email: '', code: '', password: '' })
const sending = ref(false)
const submitting = ref(false)
const router = useRouter()

async function sendCode() {
  sending.value = true
  try {
    await authApi.sendRegistrationCode(form.email)
    ElMessage.success('验证码已发送')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '验证码发送失败')
  } finally {
    sending.value = false
  }
}

async function submit() {
  submitting.value = true
  try {
    const result = await authApi.register(form.email, form.password, form.code)
    setToken(result.token)
    await router.replace('/chat')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '注册失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="flex min-h-screen items-center justify-center bg-[var(--app-bg)] px-6 py-12">
    <section class="w-full max-w-sm">
      <h1 class="text-center text-3xl font-semibold tracking-tight">创建账号</h1>
      <p class="mt-2 text-center text-sm text-[var(--app-muted)]">使用邮箱验证码注册</p>

      <el-form class="mt-8" label-position="top" @submit.prevent="submit">
        <el-form-item label="邮箱">
          <el-input v-model="form.email" type="email" size="large" autocomplete="email" />
        </el-form-item>
        <el-form-item label="验证码">
          <div class="flex w-full gap-2">
            <el-input v-model="form.code" size="large" maxlength="6" />
            <el-button size="large" :loading="sending" @click="sendCode">发送验证码</el-button>
          </div>
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="form.password" type="password" size="large" show-password autocomplete="new-password" />
        </el-form-item>
        <el-button class="mt-2 w-full" type="primary" size="large" native-type="submit" :loading="submitting">
          注册
        </el-button>
      </el-form>

      <p class="mt-6 text-center text-sm text-[var(--app-muted)]">
        已有账号？
        <router-link class="text-[var(--app-accent)] hover:underline" to="/login">返回登录</router-link>
      </p>
    </section>
  </main>
</template>
