<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Lock, Message } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import AuthShell from '@/components/AuthShell.vue'
import { useAuthStore } from '@/stores/auth'
import { AUTH_EXPIRED_REASON } from '@/constants/auth'

const form = reactive({ email: '', password: '' })
const submitting = ref(false)
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const canSubmit = computed(() => form.email.trim() && form.password)

onMounted(() => {
  if (route.query.reason !== AUTH_EXPIRED_REASON) return
  ElMessage.warning('登录已过期，请重新登录')
  const query = { ...route.query }
  delete query.reason
  void router.replace({ query })
})

async function submit() {
  if (!canSubmit.value || submitting.value) return
  submitting.value = true
  try {
    await auth.login(form.email.trim(), form.password)
    await router.replace(String(route.query.redirect ?? '/chat'))
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '登录失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AuthShell title="欢迎回来" subtitle="使用你的邮箱账号继续编程对话">
      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item label="邮箱">
          <el-input v-model="form.email" type="email" size="large" autocomplete="email" placeholder="name@example.com" :prefix-icon="Message" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            size="large"
            show-password
            autocomplete="current-password"
            placeholder="输入登录密码"
            :prefix-icon="Lock"
          />
        </el-form-item>
        <el-button class="mt-2 w-full" type="primary" size="large" native-type="submit" :loading="submitting" :disabled="!canSubmit">
          登录
        </el-button>
      </el-form>

      <template #footer><p class="mt-7 text-center text-sm text-[var(--app-muted)]">
        还没有账号？
        <router-link class="text-[var(--app-accent)] hover:underline" to="/register">邮箱注册</router-link>
      </p></template>
  </AuthShell>
</template>
