<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus-secondary'
import request from '@/config/axios'

interface Subject { kind: string; id: string; name: string }
interface Resource { id: string; parentId: string | null; name: string; folder: boolean }
interface Grant { subjectKind: string; subjectId: string; rights: number }
interface MenuOption { id: string; name: string }
interface MenuAssignmentData { options: MenuOption[]; selected: string[]; readOnly: boolean }

const endpoint = '/internal/access-policy'
const VIEW = 2
const EXPORT = 16
const EXPORT_VIEW = 32
const EXPORT_DETAIL = 64
const MANAGE = 128
const DELEGATE = 512

// 权限列：与后端 configurableRights 对齐（PANEL/SCREEN/DATASET 全列，DS/SHEET 仅查看/管理/授权）
const allColumns = [
  { key: 'view', label: '查看', value: VIEW, types: ['PANEL', 'SCREEN', 'DATASET', 'DATASOURCE', 'SPREADSHEET'] },
  { key: 'export', label: '资源', value: EXPORT, types: ['PANEL', 'SCREEN', 'DATASET'], group: '导出' },
  { key: 'exportView', label: '图表', value: EXPORT_VIEW, types: ['PANEL', 'SCREEN', 'DATASET'], group: '导出' },
  { key: 'exportDetail', label: '明细', value: EXPORT_DETAIL, types: ['PANEL', 'SCREEN', 'DATASET'], group: '导出' },
  { key: 'manage', label: '管理', value: MANAGE, types: ['PANEL', 'SCREEN', 'DATASET', 'DATASOURCE', 'SPREADSHEET'] },
  { key: 'delegate', label: '授权', value: DELEGATE, types: ['PANEL', 'SCREEN', 'DATASET', 'DATASOURCE', 'SPREADSHEET'] }
]
const resourceTypes = [
  { value: 'PANEL', label: '仪表板' },
  { value: 'SCREEN', label: '数据大屏' },
  { value: 'DATASET', label: '数据集' },
  { value: 'DATASOURCE', label: '数据源' },
  { value: 'DATA_FILLING', label: '数据填报' },
  { value: 'SPREADSHEET', label: '电子表格' }
]
const EXTRA_MENUS = [
  { id: '15', name: '组织管理中心' },
  { id: '16', name: '系统设置' },
  { id: '30', name: '工具箱' }
]

const perspective = ref('user') // user=按用户配置 | resource=按资源配置
const subjectTab = ref('user') // user | role
const section = ref('resource') // resource | menu
const resourceType = ref('PANEL')
const busy = ref(false)
const loading = ref(false)
const subjects = ref<Subject[]>([])
const resources = ref<Resource[]>([])
const resourceSearch = ref('')
const subjectSearch = ref('')
const orgOpen = ref(true)
const expanded = ref<Set<string>>(new Set())
const selectedSubjectKey = ref('')
const selectedResourceId = ref('')
// 矩阵：subjectKey -> resourceId -> rights（baseline 与 draft）
const baseline = ref<Record<string, Record<string, number>>>({})
const draft = ref<Record<string, Record<string, number>>>({})
const menusByUser = ref<Record<string, MenuAssignmentData>>({})
const menuDraft = ref<Record<string, string[]>>({})

const subjectKey = (s: Subject) => s.kind + ':' + s.id
const isBuiltin = (s: Subject) =>
  (s.kind === 'user' && s.id === '1') || (s.kind === 'role' && ['1', '2', '3'].includes(s.id))
const columns = computed(() => allColumns.filter(c => c.types.includes(resourceType.value)))

const users = computed(() => subjects.value.filter(s => s.kind === 'user'))
const roles = computed(() => subjects.value.filter(s => s.kind === 'role'))
const tabSubjects = computed(() => (subjectTab.value === 'user' ? users.value : roles.value))
const filteredSubjects = computed(() => {
  const kw = subjectSearch.value.trim().toLowerCase()
  return tabSubjects.value.filter(s => !kw || s.name.toLowerCase().includes(kw) || s.id.includes(kw))
})
const selectedSubject = computed(() => subjects.value.find(s => subjectKey(s) === selectedSubjectKey.value))
const selectedResource = computed(() => resources.value.find(r => r.id === selectedResourceId.value))

// 资源树（搜索命中节点及祖先）
const resourceTree = computed(() => {
  const kw = resourceSearch.value.trim().toLowerCase()
  const byId = new Map(resources.value.map(r => [r.id, r]))
  const children = new Map<string | null, Resource[]>()
  for (const r of resources.value) {
    const pid = r.parentId && byId.has(r.parentId) ? r.parentId : null
    if (!children.has(pid)) children.set(pid, [])
    children.get(pid)!.push(r)
  }
  const match = (r: Resource): boolean => {
    if (!kw) return true
    if (r.name.toLowerCase().includes(kw)) return true
    const parent = r.parentId ? byId.get(r.parentId) : undefined
    return !!parent && match(parent)
  }
  const build = (pid: string | null): any[] =>
    (children.get(pid) || []).filter(match).map(r => ({ ...r, children: build(r.id), _folder: r.folder }))
  return build(null)
})
const flatResources = computed(() => {
  const out: Resource[] = []
  const walk = (nodes: any[], depth: number) => {
    for (const n of nodes) {
      out.push({ ...n, parentId: n.parentId })
      if (n.children?.length) walk(n.children, depth + 1)
    }
  }
  walk(resourceTree.value, 0)
  return out
})

const rightsOf = (subject: Subject, resource: Resource) => {
  const direct = draft.value[subjectKey(subject)]?.[resource.id] || 0
  let inherited = 0
  let pid = resource.parentId
  const seen = new Set<string>()
  while (pid && !seen.has(pid)) {
    seen.add(pid)
    const parent = resources.value.find(r => r.id === pid)
    if (!parent) break
    inherited |= draft.value[subjectKey(subject)]?.[parent.id] || 0
    pid = parent.parentId
  }
  return { direct, effective: direct | inherited }
}

const setRight = (subject: Subject, resource: Resource, col: { value: number }, on: boolean) => {
  const row = draft.value[subjectKey(subject)] || (draft.value[subjectKey(subject)] = {})
  const cur = row[resource.id] || 0
  row[resource.id] = on ? cur | col.value : cur & ~col.value
}

const columnState = (col: { value: number }, rows: { subject: Subject; resource: Resource }[]) => {
  if (!rows.length) return { checked: false, indeterminate: false }
  let n = 0
  for (const { subject, resource } of rows) if (rightsOf(subject, resource).effective & col.value) n++
  return { checked: n === rows.length, indeterminate: n > 0 && n < rows.length }
}
const toggleColumn = (col: { value: number }, rows: { subject: Subject; resource: Resource }[]) => {
  const state = columnState(col, rows)
  const on = !state.checked
  for (const { subject, resource } of rows) {
    if (isBuiltin(subject)) continue
    setRight(subject, resource, col, on)
  }
}

// 按用户配置：行=资源；按资源配置：行=主体
const tableRows = computed(() => {
  if (perspective.value === 'user') {
    const s = selectedSubject.value
    if (!s) return []
    return flatResources.value.map(resource => ({ subject: s, resource, key: resource.id }))
  }
  const r = selectedResource.value
  if (!r) return []
  return tabSubjects.value.map(subject => ({ subject, resource: r, key: subjectKey(subject) }))
})

const hasChanges = computed(() => {
  for (const sk of Object.keys(draft.value)) {
    for (const rid of Object.keys(draft.value[sk])) {
      if ((draft.value[sk]?.[rid] || 0) !== (baseline.value[sk]?.[rid] || 0)) return true
    }
  }
  return false
})

const loadResources = async () => {
  loading.value = true
  resources.value = []
  baseline.value = {}
  draft.value = {}
  selectedResourceId.value = ''
  try {
    if (resourceType.value === 'DATA_FILLING') return
    const res = await request.get({ url: `${endpoint}/resources/${resourceType.value}` })
    resources.value = res.data || []
    const grantsByResource = await Promise.all(resources.value.map(async r => {
      const g = await request.get({ url: `${endpoint}/resource/${resourceType.value}/${r.id}` })
      return { id: r.id, grants: (g.data || []) as Grant[] }
    }))
    for (const s of subjects.value) {
      const sk = subjectKey(s)
      baseline.value[sk] = {}
      draft.value[sk] = {}
      for (const { id, grants } of grantsByResource) {
        const g = grants.find(x => x.subjectKind === s.kind && x.subjectId === s.id)
        const v = g?.rights || 0
        baseline.value[sk][id] = v
        draft.value[sk][id] = v
      }
    }
  } finally {
    loading.value = false
  }
}

const loadMenus = async () => {
  loading.value = true
  menusByUser.value = {}
  menuDraft.value = {}
  try {
    await Promise.all(users.value.map(async s => {
      const res = await request.get({ url: `${endpoint}/menus/${s.id}` })
      const data = res.data as MenuAssignmentData
      menusByUser.value[s.id] = data
      menuDraft.value[s.id] = (data.selected || []).slice()
    }))
  } finally {
    loading.value = false
  }
}

const menuOptions = computed(() => {
  const first = users.value[0]
  const opts = first ? (menusByUser.value[first.id]?.options || []) : []
  const merged = [...opts]
  for (const m of EXTRA_MENUS) if (!merged.some(x => x.id === m.id)) merged.push(m)
  return merged
})

const toggleMenu = (uid: string, id: string) => {
  const arr = menuDraft.value[uid] || []
  menuDraft.value[uid] = arr.includes(id) ? arr.filter(x => x !== id) : [...arr, id]
}

const save = async () => {
  if (!hasChanges.value || busy.value) return
  busy.value = true
  try {
    if (section.value === 'menu') {
      for (const s of users.value) {
        if (isBuiltin(s) || menuDraft.value[s.id] === undefined) continue
        const before = (menusByUser.value[s.id]?.selected || []).slice().sort().join(',')
        const after = menuDraft.value[s.id].slice().sort().join(',')
        if (before !== after) await request.post({ url: `${endpoint}/menus/${s.id}`, data: menuDraft.value[s.id] })
      }
    } else {
      for (const sk of Object.keys(draft.value)) {
        const [kind, id] = sk.split(':')
        for (const rid of Object.keys(draft.value[sk])) {
          const next = draft.value[sk]?.[rid] || 0
          const prev = baseline.value[sk]?.[rid] || 0
          if (next === prev) continue
          if (kind === 'user' && id === '1') continue
          if (kind === 'role' && ['1', '2', '3'].includes(id)) continue
          await request.post({
            url: `${endpoint}/resource/${resourceType.value}/${rid}`,
            data: { subjectKind: kind, subjectId: id, rights: next }
          })
        }
      }
    }
    ElMessage.success('保存成功')
    await (section.value === 'menu' ? loadMenus() : loadResources())
  } catch {
    ElMessage.error('保存失败')
  } finally {
    busy.value = false
  }
}

watch(resourceType, loadResources)
watch([section, subjectTab, perspective], () => {
  if (section.value === 'menu') void loadMenus()
  else void loadResources()
})

onMounted(async () => {
  const res = await request.get({ url: `${endpoint}/subjects` })
  subjects.value = res.data || []
  const first = filteredSubjects.value[0]
  if (first) selectedSubjectKey.value = subjectKey(first)
  await loadResources()
})
</script>

<template>
  <section class="resource-auth">
    <div class="auth-head">
      <el-radio-group v-model="perspective" :disabled="busy">
        <el-radio-button value="user">按用户配置</el-radio-button>
        <el-radio-button value="resource">按资源配置</el-radio-button>
      </el-radio-group>
      <el-button type="primary" :disabled="!hasChanges || busy" :loading="busy" @click="save">保存</el-button>
    </div>

    <div class="auth-body">
      <div class="pane subject-pane">
        <el-tabs v-model="subjectTab">
          <el-tab-pane label="用户" name="user" />
          <el-tab-pane label="角色" name="role" />
        </el-tabs>
        <el-input v-model="subjectSearch" clearable placeholder="搜索" style="margin-bottom:8px" />
        <div class="tree">
          <div class="tree-node org-node" @click="orgOpen = !orgOpen">
            <span class="caret">{{ orgOpen ? '▾' : '▸' }}</span><span class="folder">📁</span><span>默认组织</span>
          </div>
          <div v-show="orgOpen" class="tree-children">
            <div
              v-for="s in filteredSubjects"
              :key="subjectKey(s)"
              class="tree-node subject-node"
              :class="{ active: selectedSubjectKey === subjectKey(s), readonly: isBuiltin(s) }"
              @click="selectedSubjectKey = subjectKey(s)"
            >
              <span>{{ isBuiltin(s) ? '🔒' : '👤' }}</span>
              <span>{{ s.name }}</span>
              <span v-if="isBuiltin(s)" class="badge">系统</span>
            </div>
            <div v-if="!filteredSubjects.length" class="empty">无匹配项</div>
          </div>
        </div>
      </div>

      <div class="pane section-pane">
        <el-tabs v-model="section">
          <el-tab-pane label="资源权限" name="resource" />
          <el-tab-pane v-if="subjectTab === 'user'" label="菜单权限" name="menu" />
        </el-tabs>
        <div v-if="section === 'resource'" class="type-list">
          <div
            v-for="t in resourceTypes"
            :key="t.value"
            class="type-item"
            :class="{ active: resourceType === t.value, disabled: t.value === 'DATA_FILLING' }"
            @click="t.value !== 'DATA_FILLING' && (resourceType = t.value)"
          >
            {{ t.label }}<span v-if="t.value === 'DATA_FILLING'" class="tip">（待接入）</span>
          </div>
          <el-input v-model="resourceSearch" clearable placeholder="搜索名称" style="margin-top:8px" />
        </div>
        <div v-else class="menu-list">
          <div v-for="m in menuOptions" :key="m.id" class="type-item menu-item">{{ m.name }}</div>
        </div>
      </div>

      <div class="pane table-pane">
        <div v-if="section === 'resource'" class="table-wrap">
          <el-table :data="tableRows" v-loading="loading" border row-key="key">
            <el-table-column :label="perspective === 'user' ? '资源名称' : '用户 / 角色'" min-width="220">
              <template #default="scope">
                <span v-if="scope.row.resource.folder">📁 </span>{{ perspective === 'user' ? scope.row.resource.name : scope.row.subject.name }}
              </template>
            </el-table-column>
            <el-table-column v-for="c in columns" :key="c.key" min-width="86">
              <template #header>
                <el-checkbox
                  :model-value="columnState(c, tableRows).checked"
                  :indeterminate="columnState(c, tableRows).indeterminate"
                  @change="toggleColumn(c, tableRows)"
                />
                <span class="col-label">{{ c.group ? c.label : c.label }}</span>
              </template>
              <template #default="scope">
                <el-checkbox
                  :model-value="!!(rightsOf(scope.row.subject, scope.row.resource).effective & c.value)"
                  :disabled="isBuiltin(scope.row.subject)"
                  @change="(v: boolean) => setRight(scope.row.subject, scope.row.resource, c, v)"
                />
              </template>
            </el-table-column>
          </el-table>
          <p class="note">表头勾选框可对当前列批量授权；文件夹权限由下级资源继承，灰色半选表示部分资源已授权。</p>
        </div>

        <div v-else class="table-wrap">
          <el-table :data="users" v-loading="loading" border>
            <el-table-column prop="name" label="名称" min-width="220">
              <template #default="scope">
                {{ scope.row.name }}<span v-if="isBuiltin(scope.row)" class="badge">系统</span>
              </template>
            </el-table-column>
            <el-table-column label="使用" width="100">
              <template #default="scope">
                <el-checkbox
                  :model-value="(menuDraft[scope.row.id] || []).includes('1')"
                  :disabled="isBuiltin(scope.row) || !!menusByUser[scope.row.id]?.readOnly"
                  @change="toggleMenu(scope.row.id, '1')"
                />
              </template>
            </el-table-column>
            <el-table-column label="授权" width="100">
              <template #default="scope">
                <el-checkbox
                  :model-value="(menuDraft[scope.row.id] || []).includes('2')"
                  :disabled="isBuiltin(scope.row) || !!menusByUser[scope.row.id]?.readOnly"
                  @change="toggleMenu(scope.row.id, '2')"
                />
              </template>
            </el-table-column>
          </el-table>
          <p class="note">系统内置账号的菜单权限为隐式完整授权，不可修改。</p>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped lang="less">
.resource-auth { padding: 16px; height: 100%; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px; }
.auth-head { display: flex; align-items: center; justify-content: space-between; }
.auth-body { display: flex; gap: 12px; flex: 1; min-height: 0; }
.pane { background: var(--ed-bg-color); border-radius: 8px; padding: 12px; overflow: auto; }
.subject-pane { width: 240px; flex: none; }
.section-pane { width: 180px; flex: none; }
.table-pane { flex: 1; min-width: 0; }
.tree-node { display: flex; align-items: center; gap: 6px; padding: 6px 8px; border-radius: 4px; cursor: pointer; font-size: 13px; }
.tree-node:hover { background: var(--ed-fill-color-light); }
.tree-node.active { color: #3370ff; background: rgba(51,112,255,.1); }
.org-node { font-weight: 500; }
.subject-node { padding-left: 20px; }
.subject-node.readonly { color: var(--ed-text-color-secondary); }
.tree-children { padding-left: 8px; }
.caret { width: 12px; display: inline-block; }
.badge { margin-left: auto; font-size: 11px; color: #3370ff; background: rgba(51,112,255,.1); padding: 0 4px; border-radius: 4px; }
.type-list, .menu-list { margin-top: 8px; }
.type-item { padding: 8px 12px; border-radius: 6px; cursor: pointer; font-size: 13px; }
.type-item.active { color: #3370ff; background: rgba(51,112,255,.1); }
.type-item.disabled { color: var(--ed-text-color-placeholder); cursor: not-allowed; }
.menu-item { cursor: default; }
.tip { font-size: 11px; }
.col-label { margin-left: 4px; }
.empty { padding: 12px; color: var(--ed-text-color-secondary); font-size: 12px; }
.note { color: var(--ed-text-color-secondary); font-size: 12px; margin-top: 8px; }
</style>
