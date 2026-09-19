<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

const form = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })
const submitting = ref(false)
const auth = useAuthStore()
const router = useRouter()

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
  <main class="flex min-h-screen items-center justify-center bg-[var(--app-bg)] px-6">
    <section class="w-full max-w-sm">
      <h1 class="text-center text-3xl font-semibold tracking-tight">修改密码</h1>
      <p class="mt-2 text-center text-sm text-[var(--app-muted)]">首次登录后需要设置新密码</p>

      <el-form class="mt-8" label-position="top" @submit.prevent="submit">
        <el-form-item label="当前密码">
          <el-input v-model="form.currentPassword" type="password" size="large" show-password />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="form.newPassword" type="password" size="large" show-password />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="form.confirmPassword" type="password" size="large" show-password />
        </el-form-item>
        <el-button class="mt-2 w-full" type="primary" size="large" native-type="submit" :loading="submitting">
          保存新密码
        </el-button>
      </el-form>
    </section>
  </main>
</template>
