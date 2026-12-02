<template>
  <div id="de2-dingtalk-qr" class="de2-dingtalk-qr" />
</template>

<script lang="ts" setup>
import { loadScript } from '@/utils/RemoteJs'
import request from '@/config/axios'
import { onUnmounted } from 'vue'
import { ElMessage } from 'element-plus-secondary'
import { useI18n } from '@/hooks/web/useI18n'
import { dingtalkAuthorizationParams } from './dingtalkOAuth'

// 文案随增强包自带，不依赖 core 的 locales（core 保持上游原样）。
const messages = {
  'zh-CN': '无法完成钉钉扫码，请使用钉钉登录按钮或联系管理员检查回调地址',
  'zh-TW': '無法完成釘釘掃碼，請使用釘釘登入按鈕或聯絡管理員檢查回呼地址',
  'en-US':
    'DingTalk QR sign-in failed. Use the DingTalk button or ask your administrator to check the callback URL.'
}
const { locale } = useI18n()
let disposed = false
onUnmounted(() => {
  disposed = true
})

type DingtalkFrameLogin = (
  frame: { id: string; width: number; height: number },
  settings: ReturnType<typeof dingtalkAuthorizationParams>,
  onSuccess: (result: { authCode: string; state: string }) => void,
  onError: () => void
) => void

const getQrInfo = () => {
  const url = '/dingtalk/qrinfo'
  return request.get({ url })
}

const initOAuthQr = async () => {
  const showError = () => {
    if (!disposed) ElMessage.error(messages[locale.value] ?? messages['zh-CN'])
  }
  try {
    const { data } = await getQrInfo()
    if (disposed) return
    if (!data?.appKey || !data?.callBack || !data.enable || !data.valid) {
      showError()
      return
    }
    const callback = new URL(data.callBack)
    if (callback.origin !== window.location.origin) {
      showError()
      return
    }
    await loadScript(
      'https://g.alicdn.com/dingding/h5-dingtalk-login/0.21.0/ddlogin.js',
      'de-dingtalk-oauth-qr-id'
    )
    if (disposed) return
    const settings = dingtalkAuthorizationParams(data.appKey, callback.href)
    const frameLogin = (window as Window & { DTFrameLogin?: DingtalkFrameLogin }).DTFrameLogin
    if (!frameLogin) {
      showError()
      return
    }
    frameLogin(
      { id: 'de2-dingtalk-qr', width: 280, height: 300 },
      { ...settings, redirect_uri: encodeURIComponent(settings.redirect_uri) },
      result => {
        if (disposed) return
        if (!result?.authCode || result.state !== settings.state) {
          showError()
          return
        }
        callback.searchParams.set('authCode', result.authCode)
        callback.searchParams.set('state', result.state)
        window.location.assign(callback.href)
      },
      showError
    )
  } catch {
    showError()
  }
}

void initOAuthQr()
</script>

<style lang="less" scoped>
.de2-dingtalk-qr {
  margin-top: -36px;
}
</style>
