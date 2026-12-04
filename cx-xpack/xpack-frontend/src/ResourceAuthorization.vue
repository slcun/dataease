<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus-secondary'
import request from '@/config/axios'
import { useRoute } from 'vue-router'

interface Subject { kind: string; id: string; name: string }
interface Resource { id: string; parentId: string | null; name: string; folder: boolean }
interface Grant { subjectKind: string; subjectId: string; rights: number }
interface MenuOption { id: string; name: string }

const endpoint = '/internal/access-policy'
const types = [
  { value: 'PANEL', label: '仪表板' },
  { value: 'SCREEN', label: '数据大屏' },
  { value: 'DATASET', label: '数据集' },
  { value: 'SPREADSHEET', label: '电子表格' },
  { value: 'DATASOURCE', label: '数据源' }
]
const options = [
  { value: 2, label: '查看', types: ['PANEL', 'SCREEN', 'DATASET', 'DATASOURCE', 'SPREADSHEET'] },
  { value: 4, label: '使用', types: ['DATASOURCE'] },
  { value: 16, label: '资源导出', types: ['PANEL', 'SCREEN', 'DATASET'] },
  { value: 32, label: '图表导出', types: ['PANEL', 'SCREEN'] },
  { value: 64, label: '明细导出', types: ['PANEL', 'SCREEN', 'DATASET'] },
  { value: 128, label: '管理', types: ['PANEL', 'SCREEN', 'DATASET', 'DATASOURCE', 'SPREADSHEET'] },
  { value: 512, label: '转授权', types: ['PANEL', 'SCREEN', 'DATASET', 'DATASOURCE', 'SPREADSHEET'] }
]
const visibleOptions = computed(() => options.filter(item => item.types.includes(type.value)))
const route = useRoute()
const roleMenus = computed(() => route.path.endsWith('/role-menu-permissions'))
const section = computed(() => roleMenus.value ? 'menu' : 'resource')
const type = ref('PANEL')
const subjects = ref<Subject[]>([])
const resources = ref<Resource[]>([])
const subjectKey = ref('')
const resourceId = ref('')
const rights = ref<number[]>([])
const menuOptions = ref<MenuOption[]>([])
const menus = ref<string[]>([])
const menuReadOnly = ref(false)
const busy = ref(false)
const ready = ref(false)
let revision = 0
const subject = computed(() => subjects.value.find(item => key(item) === subjectKey.value))
const key = (item: Subject) => item.kind + ':' + item.id

const resourceOptions = computed(() => {
  const byId = new Map(resources.value.map(node => [node.id, node]))
  return resources.value.map(node => {
    const parts = [node.name]
    const visited = new Set([node.id])
    let parent = node.parentId ? byId.get(node.parentId) : undefined
    while (parent && !visited.has(parent.id)) {
      visited.add(parent.id)
      parts.unshift(parent.name)
      parent = parent.parentId ? byId.get(parent.parentId) : undefined
    }
    return { ...node, label: parts.join(' / ') + (node.folder ? '（文件夹）' : '') }
  })
})

const loadResources = async () => {
  const selectedType = type.value
  resourceId.value = ''
  rights.value = []
  resources.value = []
  const response = await request.get({ url: endpoint + '/resources/' + selectedType })
  if (type.value === selectedType) resources.value = response.data || []
}

const loadSelection = async () => {
  const current = ++revision
  ready.value = false
  rights.value = []
  menus.value = []
  menuOptions.value = []
  const target = subject.value
  busy.value = false
  if (!target) return
  if (section.value === 'menu' ? !target.id : !resourceId.value) return
  busy.value = true
  try {
    if (section.value === 'menu') {
      const url = target.kind === 'role'
        ? endpoint + '/role-menus/' + target.id : endpoint + '/menus/' + target.id
      const response = await request.get({ url })
      if (current !== revision) return
      menuOptions.value = response.data.options
      menus.value = response.data.selected
      menuReadOnly.value = response.data.readOnly
    } else {
      const response = await request.get({
        url: endpoint + '/resource/' + type.value + '/' + resourceId.value
      })
      if (current !== revision) return
      const mask = (response.data as Grant[])
        .filter(item => item.subjectKind === target.kind && item.subjectId === target.id)
        .reduce((value, item) => value | item.rights, 0)
      rights.value = visibleOptions.value.filter(item => (mask & item.value) !== 0).map(item => item.value)
    }
    ready.value = true
  } finally {
    if (current === revision) busy.value = false
  }
}

const save = async () => {
  const target = subject.value
  const current = revision
  if (!target || busy.value || !ready.value || (roleMenus.value && menuReadOnly.value)) return
  busy.value = true
  try {
    if (section.value === 'menu') {
      const url = target.kind === 'role'
        ? endpoint + '/role-menus/' + target.id : endpoint + '/menus/' + target.id
      await request.post({ url, data: menus.value })
    } else {
      await request.post({
        url: endpoint + '/resource/' + type.value + '/' + resourceId.value,
        data: {
          subjectKind: target.kind,
          subjectId: target.id,
          rights: visibleOptions.value
            .filter(item => rights.value.includes(item.value))
            .reduce((value, item) => value | item, 0)
        }
      })
    }
    ElMessage.success('保存成功')
  } finally {
    if (current === revision) busy.value = false
  }
}

watch(type, loadResources)
watch([subjectKey, resourceId, section], loadSelection)
onMounted(async () => {
  const response = await request.get({ url: endpoint + '/subjects' })
  subjects.value = (response.data as Subject[] || []).filter(item => !roleMenus.value || item.kind === 'role')
  if (!roleMenus.value) await loadResources()
})
</script>

<template>
  <section class="resource-auth">
    <h3>{{ roleMenus ? '角色菜单权限' : '资源转授权' }}</h3>
    <div class="selectors">
      <label>
        {{ roleMenus ? '角色' : '用户或角色' }}
        <el-select v-model="subjectKey" filterable placeholder="选择授权主体" :disabled="busy">
          <el-option
            v-for="item in subjects"
            :key="key(item)"
            :value="key(item)"
            :label="(item.kind === 'user' ? '用户 · ' : '角色 · ') + item.name"
          />
        </el-select>
      </label>
      <template v-if="section === 'resource'">
        <label>
          资源类型
          <el-select v-model="type" :disabled="busy">
            <el-option v-for="item in types" :key="item.value" v-bind="item" />
          </el-select>
        </label>
        <label>
          资源
          <el-select v-model="resourceId" filterable placeholder="选择资源" :disabled="busy">
            <el-option v-for="item in resourceOptions" :key="item.id" :value="item.id" :label="item.label" />
          </el-select>
        </label>
      </template>
    </div>
    <div v-if="section === 'resource' && subject && resourceId">
      <p>这里只显示当前主体对此资源的直接授权。文件夹授权由下级资源继承。</p>
      <el-checkbox-group v-model="rights" :disabled="busy">
        <el-checkbox v-for="item in visibleOptions" :key="item.value" :value="item.value">
          {{ item.label }}
        </el-checkbox>
      </el-checkbox-group>
      <el-button type="primary" :disabled="!ready" :loading="busy" @click="save">保存</el-button>
    </div>
    <div v-else-if="section === 'menu' && subject && ready">
      <el-checkbox-group v-model="menus" :disabled="busy || menuReadOnly">
        <el-checkbox v-for="item in menuOptions" :key="item.id" :value="item.id">
          {{ item.name }}
        </el-checkbox>
      </el-checkbox-group>
      <el-button type="primary" :disabled="menuReadOnly" :loading="busy" @click="save">保存</el-button>
    </div>
  </section>
</template>

<style scoped lang="less">
.resource-auth {
  padding: 16px;
}
.selectors {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  margin-bottom: 16px;

  label {
    display: grid;
    gap: 6px;
    min-width: 220px;
  }

  &.reversed label:first-child {
    order: 1;
  }
}
</style>
