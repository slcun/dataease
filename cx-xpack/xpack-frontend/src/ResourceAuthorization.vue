<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus-secondary'
import request from '@/config/axios'

const resources = ref<any[]>([])
const roles = ref<any[]>([])
const selected = ref<Record<string, string[]>>({})
const currentResource = ref<any>(null)

const loadRoles = async () => {
  const res = await request.get({ url: '/role/query' })
  roles.value = res.data || []
}

const loadResources = async () => {
  const res = await request.get({ url: '/internal/resource-auth/resources' })
  resources.value = res.data || []
  if (resources.value.length && !currentResource.value) {
    await selectResource(resources.value[0])
  }
}

const selectResource = async (resource: any) => {
  currentResource.value = resource
  const type = resource.type || 'panel'
  const res = await request.get({ url: `/internal/resource-auth/grants/${type}/${resource.id}` })
  selected.value = { ...selected.value, [key(resource)]: (res.data || []).map(String) }
}

const key = (resource: any) => `${resource.type || 'panel'}:${resource.id}`

const save = async () => {
  const resource = currentResource.value
  if (!resource) return
  const type = resource.type || 'panel'
  const ids = (selected.value[key(resource)] || []).map(Number)
  await request.post({ url: `/internal/resource-auth/grants/${type}/${resource.id}`, data: ids })
  ElMessage.success('保存成功')
}

onMounted(() => {
  loadRoles()
  loadResources()
})
</script>

<template>
  <div class="resource-auth">
    <h3>资源可见性</h3>
    <div class="resource-auth-body">
      <ul class="resource-list">
        <li
          v-for="item in resources"
          :key="key(item)"
          :class="{ active: currentResource && key(item) === key(currentResource) }"
          @click="selectResource(item)"
        >
          {{ item.name }}
        </li>
      </ul>
      <div v-if="currentResource" class="role-list">
        <el-checkbox-group v-model="selected[key(currentResource)]">
          <el-checkbox v-for="role in roles" :key="role.id" :value="String(role.id)">
            {{ role.name }}
          </el-checkbox>
        </el-checkbox-group>
        <el-button type="primary" @click="save">保存</el-button>
      </div>
      <div v-else class="empty">暂无数据</div>
    </div>
  </div>
</template>

<style scoped lang="less">
.resource-auth {
  padding: 16px;
}
.resource-auth-body {
  display: flex;
  gap: 16px;
}
.resource-list {
  width: 240px;
  list-style: none;
  padding: 0;
  border: 1px solid var(--el-border-color);
  li {
    padding: 8px 12px;
    cursor: pointer;
    &.active {
      background: var(--el-color-primary-light-9);
    }
  }
}
.role-list {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.empty {
  color: var(--el-text-color-secondary);
}
</style>
