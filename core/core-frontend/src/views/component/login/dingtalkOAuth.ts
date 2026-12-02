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
