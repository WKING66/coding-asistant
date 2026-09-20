<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Key, Lock, Message } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/auth'
import AuthShell from '@/components/AuthShell.vue'
import { useAuthStore } from '@/stores/auth'

const form = reactive({ email: '', code: '', password: '' })
const sending = ref(false)
const submitting = ref(false)
const cooldown = ref(0)
const router = useRouter()
const auth = useAuthStore()
let cooldownTimer: ReturnType<typeof setInterval> | undefined
const emailValid = computed(() => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()))
const passwordBytes = computed(() => new TextEncoder().encode(form.password).length)
const canSubmit = computed(() => emailValid.value && /^\d{6}$/.test(form.code)
  && passwordBytes.value >= 8 && passwordBytes.value <= 72)

async function sendCode() {
  if (!emailValid.value) {
    ElMessage.warning('请输入正确的邮箱地址')
    return
  }
  if (sending.value || cooldown.value) return
  sending.value = true
  try {
    await authApi.sendRegistrationCode(form.email.trim())
    ElMessage.success('验证码已发送')
    cooldown.value = 60
    cooldownTimer = setInterval(() => {
      cooldown.value -= 1
      if (cooldown.value <= 0 && cooldownTimer) clearInterval(cooldownTimer)
    }, 1000)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '验证码发送失败')
  } finally {
    sending.value = false
  }
}

async function submit() {
  if (!canSubmit.value || submitting.value) return
  submitting.value = true
  try {
    await auth.register(form.email.trim(), form.password, form.code)
    await router.replace('/chat')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '注册失败')
  } finally {
    submitting.value = false
  }
}

onBeforeUnmount(() => {
  if (cooldownTimer) clearInterval(cooldownTimer)
})
</script>

<template>
  <AuthShell title="创建账号" subtitle="验证邮箱后即可开始使用 AI 编程助手">
      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item label="邮箱">
          <el-input v-model="form.email" type="email" size="large" autocomplete="email" placeholder="name@example.com" :prefix-icon="Message" />
        </el-form-item>
        <el-form-item label="验证码">
          <div class="flex w-full gap-2">
            <el-input v-model="form.code" size="large" maxlength="6" inputmode="numeric" placeholder="6 位验证码" :prefix-icon="Key" @input="form.code = form.code.replace(/\D/g, '').slice(0, 6)" />
            <el-button class="w-32" size="large" :loading="sending" :disabled="!emailValid || cooldown > 0" @click="sendCode">
              {{ cooldown ? `${cooldown}s 后重发` : '发送验证码' }}
            </el-button>
          </div>
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="form.password" type="password" size="large" show-password autocomplete="new-password" placeholder="设置登录密码" :prefix-icon="Lock" />
          <p class="mt-1 text-xs text-[var(--app-muted)]">密码长度为 8–72 个 UTF-8 字节。</p>
        </el-form-item>
        <el-button class="mt-2 w-full" type="primary" size="large" native-type="submit" :loading="submitting" :disabled="!canSubmit">
          注册
        </el-button>
      </el-form>

      <template #footer><p class="mt-7 text-center text-sm text-[var(--app-muted)]">
        已有账号？
        <router-link class="text-[var(--app-accent)] hover:underline" to="/login">返回登录</router-link>
      </p></template>
  </AuthShell>
</template>
