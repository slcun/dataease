const stateKey = 'dataease.dingtalk.oauth.state'
export const isDingtalkOAuth = (state: string | null) =>
  !!state?.startsWith('fit2cloud-dingtalk-oauth-')

export const dingtalkAuthorizationParams = (clientId: string, redirectUri: string) => {
  const random = crypto.getRandomValues(new Uint8Array(24))
  const state =
    'fit2cloud-dingtalk-oauth-' +
    Array.from(random, byte => byte.toString(16).padStart(2, '0')).join('')
  sessionStorage.setItem(stateKey, state)
  return {
    client_id: clientId,
    redirect_uri: redirectUri,
    response_type: 'code',
    scope: 'openid',
    prompt: 'consent',
    state
  }
}

export const dingtalkAuthorizationUrl = (clientId: string, redirectUri: string) => {
  const url = new URL('https://login.dingtalk.com/oauth2/auth')
  url.search = new URLSearchParams(dingtalkAuthorizationParams(clientId, redirectUri)).toString()
  return url.toString()
}

export const consumeDingtalkOAuthState = (state: string) => {
  if (sessionStorage.getItem(stateKey) !== state) return false
  sessionStorage.removeItem(stateKey)
  return true
}

// 供核心登录回调使用：非 OAuth 回调直接放行，交给上游的 code 流程；OAuth 回调的 state 只能消费一次。
export const acceptCallback = (state: string) =>
  !isDingtalkOAuth(state) || consumeDingtalkOAuthState(state)

export default { isDingtalkOAuth, acceptCallback }
