import request from '@/config/axios'

export const loadPluginApi = (key: string) =>
  request.get({ url: `/xpackComponent/contentPlugin/${key}` })

export const xpackModelApi = () => request.get({ url: '/xpackModel' })

// 自研增强包探测：/xpackModel 只表示官方 X-Pack，自研入口需单独判断。
// 未挂载时该端点 404 属正常情况，本地处理错误，不弹提示。
export const cxXpackAvailableApi = () =>
  request.get({ url: '/cxXpackAvailable', handleErrorLocally: true })
