<template>
  <el-button @click="loginWithDingtalk">
    <el-icon class="el-icon--left"><logoDingtalk class="svg-icon" /></el-icon>
    {{ t('login.dingtalk_login') }}
  </el-button>
</template>

<script lang="ts" setup>
import logoDingtalk from '@/assets/svg/logo_dingtalk.svg'
import request from '@/config/axios'
import { useI18n } from '@/hooks/web/useI18n'
import { dingtalkAuthorizationUrl } from './dingtalkOAuth'

const { t } = useI18n()
const loginWithDingtalk = async () => {
  const { data } = await request.get({ url: '/dingtalk/qrinfo' })
  if (data?.enable && data?.valid && data?.appKey && data?.callBack) {
    window.location.assign(dingtalkAuthorizationUrl(data.appKey, data.callBack))
  }
}
</script>
