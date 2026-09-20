<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AuthShell from '@/components/AuthShell.vue'
import { useAuthStore } from '@/stores/auth'

const form = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })
const submitting = ref(false)
const auth = useAuthStore()
const router = useRouter()
const newPasswordBytes = computed(() => new TextEncoder().encode(form.newPassword).length)
const canSubmit = computed(() => form.currentPassword && form.newPassword === form.confirmPassword
  && newPasswordBytes.value >= 8 && newPasswordBytes.value <= 72)

async function submit() {
  if (form.newPassword !== form.confirmPassword) {
    ElMessage.error('两次输入的新密码不一致')
    return
  }
  submitting.value = true
  try {
    await auth.changePassword(form.currentPassword, form.newPassword)
    ElMessage.success('密码已修改')
    await router.replace('/chat')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '密码修改失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AuthShell title="修改密码" :subtitle="auth.user?.mustChangePassword ? '首次登录需要先设置一个新密码' : '定期更新密码可以提高账号安全性'">
      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item label="当前密码">
          <el-input v-model="form.currentPassword" type="password" size="large" show-password autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="form.newPassword" type="password" size="large" show-password autocomplete="new-password" />
          <p class="mt-1 text-xs text-[var(--app-muted)]">8–72 个 UTF-8 字节，且不能与当前密码相同。</p>
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="form.confirmPassword" type="password" size="large" show-password autocomplete="new-password" />
        </el-form-item>
        <el-button class="mt-2 w-full" type="primary" size="large" native-type="submit" :loading="submitting" :disabled="!canSubmit">
          保存新密码
        </el-button>
      </el-form>
      <template v-if="!auth.user?.mustChangePassword" #footer>
        <p class="mt-7 text-center text-sm"><router-link class="text-[var(--app-accent)] hover:underline" to="/chat">返回聊天</router-link></p>
      </template>
  </AuthShell>
</template>
