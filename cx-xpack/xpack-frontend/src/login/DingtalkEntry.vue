<template>
  <el-button @click="loginWithDingtalk">
    <el-icon class="el-icon--left"><logoDingtalk class="svg-icon" /></el-icon>
    {{ label }}
  </el-button>
</template>

<script lang="ts" setup>
import logoDingtalk from '@/assets/svg/logo_dingtalk.svg'
import request from '@/config/axios'
import { computed } from 'vue'
import { useI18n } from '@/hooks/web/useI18n'
import { dingtalkAuthorizationUrl } from './dingtalkOAuth'

// 文案随增强包自带，不依赖 core 的 locales（core 保持上游原样）。
const labels = {
  'zh-CN': '钉钉登录',
  'zh-TW': '釘釘登入',
  'en-US': 'Sign in with DingTalk'
}

const { locale } = useI18n()
const label = computed(() => labels[locale.value] ?? labels['zh-CN'])
const loginWithDingtalk = async () => {
  const { data } = await request.get({ url: '/dingtalk/qrinfo' })
  if (data?.enable && data?.valid && data?.appKey && data?.callBack) {
    window.location.assign(dingtalkAuthorizationUrl(data.appKey, data.callBack))
  }
}
</script>
