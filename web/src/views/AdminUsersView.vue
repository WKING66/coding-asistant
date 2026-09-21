<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ArrowLeft, Plus, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ApiError } from '@/api/http'
import { usersApi, type ManagedUser } from '@/api/users'

const users = ref<ManagedUser[]>([])
const loading = ref(false)
const keyword = ref('')
const page = ref(1)
const pageSize = 20
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const form = reactive({ email: '', password: '' })

async function loadUsers() {
  loading.value = true
  try {
    const result = await usersApi.list(page.value, pageSize, keyword.value.trim())
    users.value = result.items
    total.value = result.total
  } catch (error) {
    ElMessage.error(error instanceof ApiError ? error.message : '用户列表加载失败')
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  void loadUsers()
}

function openCreateDialog() {
  form.email = ''
  form.password = ''
  dialogVisible.value = true
}

async function createAdmin() {
  if (!form.email.trim() || form.password.length < 8) {
    ElMessage.warning('请输入邮箱和至少 8 位的初始密码')
    return
  }
  saving.value = true
  try {
    await usersApi.createAdmin(form.email, form.password)
    dialogVisible.value = false
    ElMessage.success('管理员已创建，首次登录需修改密码')
    await loadUsers()
  } catch (error) {
    ElMessage.error(error instanceof ApiError ? error.message : '管理员创建失败')
  } finally {
    saving.value = false
  }
}

async function toggleStatus(user: ManagedUser) {
  const nextStatus = user.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  const action = nextStatus === 'DISABLED' ? '禁用' : '启用'
  try {
    await ElMessageBox.confirm(`确定${action}用户 ${user.email}？`, `${action}用户`, {
      type: nextStatus === 'DISABLED' ? 'warning' : 'info',
      confirmButtonText: `确认${action}`,
      cancelButtonText: '取消',
    })
    await usersApi.updateStatus(user.id, nextStatus)
    ElMessage.success(`用户已${action}`)
    await loadUsers()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(error instanceof ApiError ? error.message : `${action}失败`)
  }
}

onMounted(loadUsers)
</script>

<template>
  <div class="min-h-screen bg-[var(--app-bg)]">
    <header class="border-b border-[var(--app-border)] px-4 py-4 sm:px-6">
      <div class="mx-auto flex max-w-6xl items-center justify-between gap-4">
        <div class="flex items-center gap-3">
          <router-link to="/chat"><el-button text :icon="ArrowLeft">返回聊天</el-button></router-link>
          <h1 class="text-xl font-semibold">用户管理</h1>
        </div>
        <el-button type="primary" :icon="Plus" @click="openCreateDialog">添加管理员</el-button>
      </div>
    </header>

    <main class="mx-auto max-w-6xl px-4 py-8 sm:px-6">
      <nav class="mb-6 flex gap-2 text-sm">
        <router-link class="rounded-lg bg-black/5 px-3 py-2 font-medium dark:bg-white/10" to="/admin/users">用户管理</router-link>
        <router-link class="rounded-lg px-3 py-2 hover:bg-black/5 dark:hover:bg-white/5" to="/admin/providers">模型配置</router-link>
        <router-link class="rounded-lg px-3 py-2 hover:bg-black/5 dark:hover:bg-white/5" to="/admin/runner-config">代码运行</router-link>
      </nav>

      <div class="mb-5 flex max-w-md gap-2">
        <el-input v-model="keyword" clearable placeholder="按邮箱搜索" @keyup.enter="search" @clear="search" />
        <el-button :icon="Search" @click="search">搜索</el-button>
      </div>

      <el-table v-loading="loading" :data="users" class="w-full">
        <el-table-column prop="email" label="邮箱" min-width="220" />
        <el-table-column label="角色" width="110">
          <template #default="{ row }"><el-tag :type="row.role === 'ADMIN' ? 'primary' : 'info'">{{ row.role === 'ADMIN' ? '管理员' : '普通用户' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }"><el-tag :type="row.status === 'ACTIVE' ? 'success' : 'danger'">{{ row.status === 'ACTIVE' ? '正常' : '已禁用' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="创建时间" min-width="180">
          <template #default="{ row }">{{ new Date(row.createdAt).toLocaleString() }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.role === 'USER'" link :type="row.status === 'ACTIVE' ? 'danger' : 'primary'" @click="toggleStatus(row)">
              {{ row.status === 'ACTIVE' ? '禁用' : '启用' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="mt-5 flex justify-end">
        <el-pagination v-model:current-page="page" :page-size="pageSize" :total="total" layout="total, prev, pager, next" @current-change="loadUsers" />
      </div>
    </main>

    <el-dialog v-model="dialogVisible" title="添加管理员" width="min(92vw, 460px)">
      <el-form label-position="top" @submit.prevent="createAdmin">
        <el-form-item label="邮箱"><el-input v-model="form.email" type="email" autocomplete="off" /></el-form-item>
        <el-form-item label="初始密码">
          <el-input v-model="form.password" type="password" show-password autocomplete="new-password" />
          <p class="mt-1 text-xs text-[var(--app-muted)]">8–72 字节，管理员首次登录后必须修改。</p>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="createAdmin">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>
