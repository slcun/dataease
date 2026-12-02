<script setup lang="ts">
import { defineAsyncComponent, type Component } from 'vue'

// 内部个人中心的实现位于增强包，源码不在时页面不渲染。
const pages = import.meta.glob<Component>('@cx-xpack/user-center/UserCenter.vue', {
  import: 'default'
})
const load = Object.values(pages)[0]
const UserCenter = load ? defineAsyncComponent(load) : undefined
</script>

<template>
  <component :is="UserCenter" v-if="UserCenter" />
</template>
