import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import { createRequire } from 'node:module'

const require = createRequire(new URL('../package.json', import.meta.url))
const QRCode = require('qrcode')

const inviteSource = readFileSync(new URL('../src/views/adminInvite.vue', import.meta.url), 'utf8')
const script = inviteSource
  .split('<script>')[1]
  .split('</script>')[0]
  .replace(/^import .*$/gm, '')
  .replace('export default', 'component =')

const routerSource = readFileSync(new URL('../src/router/index.js', import.meta.url), 'utf8')
const permissionSource = readFileSync(new URL('../src/permission.js', import.meta.url), 'utf8')
const userIndexSource = readFileSync(new URL('../src/views/system/user/index.vue', import.meta.url), 'utf8')

const TOKEN = 'a'.repeat(64)
const OT = 'b'.repeat(64)

function createFixture({ pathname = '/admin-invite', search = '', ua = 'Desktop' } = {}) {
  const calls = []
  const tokens = []
  const nav = []
  const replaced = []
  let reply = { code: 200 }

  const context = {
    component: null,
    URLSearchParams,
    Date,
    Promise,
    navigator: { userAgent: ua },
    location: {
      origin: 'https://shzxj.lk01.cn',
      pathname,
      search,
      hash: '',
      assign: url => nav.push({ type: 'assign', url }),
      replace: url => nav.push({ type: 'replace', url })
    },
    history: {
      replaceState: (_state, _title, url) => replaced.push(url)
    },
    setToken: t => tokens.push(t),
    QRCode,
    fetch: async (url, opts) => {
      calls.push({ url, opts, body: JSON.parse(opts.body) })
      return {
        ok: reply.code === 200,
        json: async () => reply
      }
    }
  }

  vm.runInNewContext(script, context)
  const comp = context.component
  const state = comp.data()
  for (const [k, fn] of Object.entries(comp.methods)) {
    state[k] = fn.bind(state)
  }

  return {
    comp,
    state,
    calls,
    tokens,
    nav,
    replaced,
    setReply(next) {
      reply = next
    }
  }
}

test('PC landing strips raw token from URL, inspects invite, and renders QR code locally', async () => {
  const f = createFixture({
    pathname: '/admin-invite',
    search: `?token=${TOKEN}`,
    ua: 'Mozilla/5.0 (Macintosh; Intel Mac OS X)'
  })
  f.setReply({
    code: 200,
    roleName: '运营管理员',
    deptName: '总部',
    inviteeLabel: '张三',
    expiresAt: '2026-12-31 23:59:59',
    inWechat: false
  })

  await f.state.initFromLocation()

  assert.deepEqual(f.replaced, ['/admin-invite'])
  assert.equal(f.calls.length, 1)
  assert.equal(f.calls[0].url, '/api/system/auth/guanjia/invite/inspect')
  assert.equal(f.calls[0].body.token, TOKEN)
  assert.equal(f.calls[0].opts.credentials, 'same-origin')
  assert.equal(f.calls[0].opts.cache, 'no-store')
  assert.equal(f.state.inviteMeta.roleName, '运营管理员')
  assert.match(f.state.qrImage, /^data:image\/png;base64,/)
  assert.equal(f.state.errorMessage, '')
})

test('WeChat landing starts native snsapi_base authorization redirect without QR code', async () => {
  const f = createFixture({
    pathname: '/admin-invite',
    search: `?token=${TOKEN}`,
    ua: 'Mozilla/5.0 MicroMessenger/8.0.50'
  })
  f.setReply({
    code: 200,
    roleName: '内容编辑',
    inviteeLabel: '李四',
    expiresAt: '2026-12-31 23:59:59',
    inWechat: true
  })

  await f.state.initFromLocation()
  assert.equal(f.state.isWechat, true)
  assert.equal(f.state.qrImage, '')

  const oauthUrl = 'https://open.weixin.qq.com/connect/oauth2/authorize?appid=wx123#wechat_redirect'
  f.setReply({ code: 200, authorizeUrl: oauthUrl })
  await f.state.startWechatAuth()

  assert.equal(f.calls[1].url, '/api/system/auth/guanjia/invite/start')
  assert.deepEqual(f.nav, [{ type: 'assign', url: oauthUrl }])
})

test('Complete mode validates form fields, submits onboardingTicket, stores JWT and enters /index', async () => {
  const f = createFixture({
    pathname: '/admin-invite/complete',
    search: `?ot=${OT}`,
    ua: 'MicroMessenger'
  })

  await f.state.initFromLocation()
  assert.equal(f.state.isCompleteMode, true)
  assert.deepEqual(f.replaced, ['/admin-invite/complete'])
  assert.equal(f.state.onboardingTicket, OT)

  // Reserved username blocked client-side before request
  f.state.form = {
    nickName: '王五',
    phonenumber: '13911112222',
    userName: 'admin',
    password: 'Password123',
    confirmPassword: 'Password123'
  }
  await f.state.submitOnboarding()
  assert.equal(f.calls.length, 0)
  assert.match(f.state.errorMessage, /保留字/)

  // Valid form completes onboarding
  f.state.form.userName = 'wangwu_ops'
  f.setReply({ code: 200, token: 'jwt-onboarded-token', userName: 'wangwu_ops' })
  await f.state.submitOnboarding()

  assert.equal(f.calls.length, 1)
  assert.equal(f.calls[0].url, '/api/system/auth/guanjia/invite/complete')
  assert.equal(f.calls[0].body.onboardingTicket, OT)
  assert.equal(f.calls[0].body.userName, 'wangwu_ops')
  assert.deepEqual(f.tokens, ['jwt-onboarded-token'])
  assert.deepEqual(f.nav, [{ type: 'replace', url: '/index' }])
})

test('Routes, permission whitelist and user management invite UI hooks are wired', () => {
  assert.ok(routerSource.includes("path: '/admin-invite'"))
  assert.ok(routerSource.includes("path: '/admin-invite/complete'"))
  assert.ok(permissionSource.includes("'/admin-invite'"))
  assert.ok(permissionSource.includes("'/admin-invite/complete'"))
  assert.ok(userIndexSource.includes('微信邀请管理员'))
  assert.ok(userIndexSource.includes('仅看后台管理员'))
  assert.ok(userIndexSource.includes('解绑微信'))
})
