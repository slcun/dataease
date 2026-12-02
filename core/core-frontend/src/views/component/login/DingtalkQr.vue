<template>
  <div id="de2-dingtalk-qr" :class="{ 'de2-dingtalk-qr': !isBind }" />
</template>

<script lang="ts" setup>
import { loadScript } from '@/utils/RemoteJs'
import request from '@/config/axios'
import { propTypes } from '@/utils/propTypes'
import { onUnmounted } from 'vue'
import { ElMessage } from 'element-plus-secondary'
import { useI18n } from '@/hooks/web/useI18n'
import { dingtalkAuthorizationParams } from './dingtalkOAuth'
interface DingtalkQrInfo {
  client_id?: string
  state?: string
  redirect_uri?: string
}

const props = defineProps({
  isBind: propTypes.bool.def(false),
  bindState: propTypes.string.def(''),
  bindRedirectUri: propTypes.string.def('')
})
const emit = defineEmits(['finish'])
const { t } = useI18n()
const remoteJsUrl = 'https://g.alicdn.com/dingding/dinglogin/0.0.5/ddLogin.js'
const jsId = 'de-dingtalk-qr-id'
let disposed = false
let removeMessageListener: (() => void) | undefined
onUnmounted(() => {
  disposed = true
  removeMessageListener?.()
})
const init = () => {
  if (!props.isBind) {
    void initOAuthQr()
    return
  }
  if (props.isBind && (!props.bindState || !props.bindRedirectUri)) return
  loadScript(remoteJsUrl, jsId).then(() => {
    getQrInfo().then(res => {
      if (disposed) return
      const data = formatQrResult(res.data)
      loadQr(data.client_id, data.state, data.redirect_uri)
    })
  })
}

type DingtalkFrameLogin = (
  frame: { id: string; width: number; height: number },
  settings: ReturnType<typeof dingtalkAuthorizationParams>,
  onSuccess: (result: { authCode: string; state: string }) => void,
  onError: () => void
) => void

const initOAuthQr = async () => {
  const showError = () => {
    if (!disposed) ElMessage.error(t('login.dingtalk_qr_failed'))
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

const getQrInfo = () => {
  const url = '/dingtalk/qrinfo'
  return request.get({ url })
}

const formatQrResult = (data): DingtalkQrInfo => {
  const result = { client_id: null, state: null, redirect_uri: null } as unknown as DingtalkQrInfo
  result.client_id = data.appKey
  result.state = 'fit2cloud-dingtalk-qr'
  result.redirect_uri = data.callBack
  if (props.isBind) {
    result.state = props.bindState
    result.redirect_uri = props.bindRedirectUri
  }
  return result
}

const loadQr = (APPID, STATE, REDIRECT_URI) => {
  const redUrl = encodeURIComponent(REDIRECT_URI)
  let url = `https://oapi.dingtalk.com/connect/oauth2/sns_authorize?appid=${APPID}&response_type=code&scope=snsapi_login&state=${STATE}&redirect_uri=${redUrl}`
  const obj = DDLogin({
    id: 'de2-dingtalk-qr',
    goto: encodeURIComponent(url),
    style: 'border:none;background-color:#FFFFFF;',
    width: '280',
    height: '300'
  })
  const handleMessage = function (event) {
    const origin = event.origin
    if (origin == 'https://login.dingtalk.com') {
      const loginTmpCode = event.data
      url += '&loginTmpCode=' + loginTmpCode
      window.location.href = url
    }
  }
  window.addEventListener('message', handleMessage, false)
  removeMessageListener = () => window.removeEventListener('message', handleMessage, false)
}
init()
</script>
<style lang="less" scoped>
.de2-dingtalk-qr {
  margin-top: -36px;
}
</style>
