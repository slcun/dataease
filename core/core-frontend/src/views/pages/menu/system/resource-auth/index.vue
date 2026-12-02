<script setup lang="ts">
import { defineAsyncComponent, type Component } from 'vue'

const pages = import.meta.glob<Component>('@cx-xpack/ResourceAuthorization.vue', {
  import: 'default'
})
const load = Object.values(pages)[0]
const ResourceAuthorization = load ? defineAsyncComponent(load) : undefined
</script>

<template>
  <component :is="ResourceAuthorization" v-if="ResourceAuthorization" />
</template>
