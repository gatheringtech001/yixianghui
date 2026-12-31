<template>
  <main class="admin-invite-page">
    <section class="invite-card">
      <header class="invite-header">
        <h1>{{ isCompleteMode ? '完善管理员信息' : '后台管理员微信邀请' }}</h1>
        <p class="subtitle">
          {{ isCompleteMode ? '微信已验证，请设置您的姓名、手机号及登录凭据' : '完成微信授权并设置资料后即可进入后台' }}
        </p>
      </header>

      <!-- 模式 A：邀请落地页 /admin-invite?token=... -->
      <div v-if="!isCompleteMode" class="invite-body">
        <div v-if="loading" class="status-box" role="status">正在验证邀请链接…</div>

        <div v-else-if="errorMessage" class="error-box" role="alert">
          <p class="error-title">邀请暂不可用</p>
          <p class="error-detail">{{ errorMessage }}</p>
          <router-link class="plain-link" to="/login">返回登录页</router-link>
        </div>

        <div v-else class="invite-content">
          <dl class="meta-list">
            <div class="meta-row">
              <dt>授予角色</dt>
              <dd>{{ inviteMeta.roleName || '后台管理员' }}</dd>
            </div>
            <div v-if="inviteMeta.deptName" class="meta-row">
              <dt>归属部门</dt>
              <dd>{{ inviteMeta.deptName }}</dd>
            </div>
            <div v-if="inviteMeta.inviteeLabel" class="meta-row">
              <dt>邀请备注</dt>
              <dd>{{ inviteMeta.inviteeLabel }}</dd>
            </div>
            <div v-if="inviteMeta.expiresAt" class="meta-row">
              <dt>有效期至</dt>
              <dd>{{ inviteMeta.expiresAt }}</dd>
            </div>
          </dl>

          <!-- 微信内直接授权 -->
          <div v-if="isWechat" class="action-area">
            <el-button
              type="success"
              class="primary-btn"
              :loading="starting"
              @click="startWechatAuth"
            >
              微信授权并继续
            </el-button>
          </div>

          <!-- PC 浏览器：展示当前邀请链接二维码，引导微信扫码 -->
          <div v-else class="qr-area">
            <img
              v-if="qrImage"
              :src="qrImage"
              width="220"
              height="220"
              alt="使用手机微信扫码打开管理员邀请链接"
            />
            <p class="qr-tip">请用手机微信扫码打开完成授权与设置</p>
          </div>
        </div>
      </div>

      <!-- 模式 B：微信授权后完善资料 /admin-invite/complete?ot=... -->
      <div v-else class="complete-body">
        <div v-if="errorMessage && !onboardingTicket" class="error-box" role="alert">
          <p class="error-title">授权会话已失效</p>
          <p class="error-detail">{{ errorMessage }}</p>
          <router-link class="plain-link" to="/login">返回登录页</router-link>
        </div>

        <el-form
          v-else
          ref="completeForm"
          :model="form"
          :rules="rules"
          label-position="top"
          class="complete-form"
          @submit.native.prevent="submitOnboarding"
        >
          <el-alert
            v-if="errorMessage"
            :title="errorMessage"
            type="error"
            :closable="false"
            show-icon
            class="form-alert"
          />

          <el-form-item label="姓名 / 昵称" prop="nickName">
            <el-input
              v-model="form.nickName"
              placeholder="2-30 位中文或英文姓名"
              maxlength="30"
              autocomplete="name"
            />
          </el-form-item>

          <el-form-item label="手机号码" prop="phonenumber">
            <el-input
              v-model="form.phonenumber"
              placeholder="11 位中国大陆手机号"
              maxlength="11"
              inputmode="tel"
              autocomplete="tel"
            />
          </el-form-item>

          <el-form-item label="后台登录名" prop="userName">
            <el-input
              v-model="form.userName"
              placeholder="字母开头，3-30 位字母/数字/_.-"
              maxlength="30"
              autocomplete="username"
            />
          </el-form-item>

          <el-form-item label="登录密码" prop="password">
            <el-input
              v-model="form.password"
              type="password"
              placeholder="8-20 位，须含字母与数字"
              maxlength="20"
              show-password
              autocomplete="new-password"
            />
          </el-form-item>

          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input
              v-model="form.confirmPassword"
              type="password"
              placeholder="再次输入登录密码"
              maxlength="20"
              show-password
              autocomplete="new-password"
              @keyup.enter.native="submitOnboarding"
            />
          </el-form-item>

          <el-button
            type="success"
            class="primary-btn"
            :loading="submitting"
            @click="submitOnboarding"
          >
            {{ submitting ? '正在开通…' : '完成开通并进入后台' }}
          </el-button>
        </el-form>
      </div>
    </section>
  </main>
</template>

<script>
import QRCode from 'qrcode'
import { setToken } from '@/utils/auth'

const ROOT = '/api/system/auth/guanjia/invite'
const HEX64 = /^[a-f0-9]{64}$/
const PHONE_RE = /^1[3-9]\d{9}$/
const USERNAME_RE = /^[a-zA-Z][a-zA-Z0-9_.-]{2,29}$/
const RESERVED_USERNAMES = ['admin', 'administrator', 'root', 'superadmin', 'system']

export default {
  name: 'AdminInvite',
  data() {
    const validateUserName = (rule, value, callback) => {
      const text = (value || '').trim()
      if (!text) {
        callback(new Error('请输入登录名'))
      } else if (!USERNAME_RE.test(text)) {
        callback(new Error('需字母开头，3-30 位，仅支持字母、数字及 _ . -'))
      } else if (RESERVED_USERNAMES.indexOf(text.toLowerCase()) !== -1) {
        callback(new Error('该登录名为保留字，请更换'))
      } else {
        callback()
      }
    }
    const validatePassword = (rule, value, callback) => {
      const text = value || ''
      if (!text) {
        callback(new Error('请设置登录密码'))
      } else if (text.length < 8 || text.length > 20) {
        callback(new Error('密码长度需为 8-20 位'))
      } else if (/[<>"'|\\]/.test(text)) {
        callback(new Error('密码不能包含非法字符'))
      } else if (!/[a-zA-Z]/.test(text) || !/\d/.test(text)) {
        callback(new Error('密码须同时包含字母和数字'))
      } else {
        callback()
      }
    }
    const validateConfirmPassword = (rule, value, callback) => {
      if (!value) {
        callback(new Error('请再次输入密码'))
      } else if (value !== this.form.password) {
        callback(new Error('两次输入的密码不一致'))
      } else {
        callback()
      }
    }
    return {
      isCompleteMode: false,
      isWechat: false,
      loading: true,
      starting: false,
      submitting: false,
      inviteToken: '',
      onboardingTicket: '',
      qrImage: '',
      errorMessage: '',
      inviteMeta: {
        roleName: '',
        deptName: '',
        inviteeLabel: '',
        expiresAt: ''
      },
      form: {
        nickName: '',
        phonenumber: '',
        userName: '',
        password: '',
        confirmPassword: ''
      },
      rules: {
        nickName: [
          { required: true, message: '请输入姓名或昵称', trigger: 'blur' },
          { min: 2, max: 30, message: '长度需为 2-30 位', trigger: 'blur' }
        ],
        phonenumber: [
          { required: true, message: '请输入手机号码', trigger: 'blur' },
          { pattern: PHONE_RE, message: '请输入正确的 11 位手机号', trigger: 'blur' }
        ],
        userName: [
          { required: true, validator: validateUserName, trigger: 'blur' }
        ],
        password: [
          { required: true, validator: validatePassword, trigger: 'blur' }
        ],
        confirmPassword: [
          { required: true, validator: validateConfirmPassword, trigger: 'blur' }
        ]
      }
    }
  },
  created() {
    this.initFromLocation()
  },
  methods: {
    async request(path, body) {
      const response = await fetch(ROOT + path, {
        method: 'POST',
        credentials: 'same-origin',
        cache: 'no-store',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body || {})
      })
      const result = await response.json()
      if (!response.ok || result.code !== 200) {
        throw new Error(result.msg || '操作失败，请重试')
      }
      return result
    },
    async initFromLocation() {
      this.isWechat = /MicroMessenger/i.test(navigator.userAgent || '')
      const pathname = location.pathname || ''
      const params = new URLSearchParams(location.search || '')
      const isComplete = pathname.indexOf('/admin-invite/complete') !== -1
      this.isCompleteMode = isComplete

      if (isComplete) {
        const ot = (params.get('ot') || '').trim()
        if (location.search || location.hash) {
          history.replaceState(null, '', pathname)
        }
        this.loading = false
        if (!HEX64.test(ot)) {
          this.errorMessage = '授权会话缺失或已失效，请在微信中重新打开邀请链接'
          return
        }
        this.onboardingTicket = ot
        return
      }

      const token = (params.get('token') || '').trim()
      const fullInviteUrl = location.origin + '/admin-invite?token=' + token
      // 立刻剥离地址栏明文 token，避免 Referer / 历史记录泄露
      if (location.search || location.hash) {
        history.replaceState(null, '', pathname || '/admin-invite')
      }
      if (!HEX64.test(token)) {
        this.loading = false
        this.errorMessage = '邀请链接无效或已损坏，请联系管理员重新生成'
        return
      }
      this.inviteToken = token
      await this.inspectInvite(fullInviteUrl)
    },
    async inspectInvite(fullInviteUrl) {
      this.loading = true
      this.errorMessage = ''
      try {
        const result = await this.request('/inspect', { token: this.inviteToken })
        this.inviteMeta = {
          roleName: result.roleName || '',
          deptName: result.deptName || '',
          inviteeLabel: result.inviteeLabel || '',
          expiresAt: result.expiresAt || ''
        }
        if (!this.isWechat) {
          this.qrImage = await QRCode.toDataURL(fullInviteUrl, {
            width: 220,
            margin: 2,
            errorCorrectionLevel: 'M'
          })
        }
      } catch (err) {
        this.errorMessage = err.message || '邀请链接无效或已过期'
      } finally {
        this.loading = false
      }
    },
    async startWechatAuth() {
      if (this.starting || !this.inviteToken) return
      this.starting = true
      this.errorMessage = ''
      try {
        const result = await this.request('/start', { token: this.inviteToken })
        if (!result.authorizeUrl) {
          throw new Error('未能获取微信授权地址，请重试')
        }
        location.assign(result.authorizeUrl)
      } catch (err) {
        this.errorMessage = err.message || '无法发起微信授权'
        this.starting = false
      }
    },
    validateFormFields() {
      const nick = (this.form.nickName || '').trim()
      const phone = (this.form.phonenumber || '').trim()
      const userName = (this.form.userName || '').trim()
      const password = this.form.password || ''
      const confirmPassword = this.form.confirmPassword || ''
      if (nick.length < 2 || nick.length > 30) return '请输入 2-30 位姓名或昵称'
      if (!PHONE_RE.test(phone)) return '请输入正确的 11 位手机号码'
      if (!USERNAME_RE.test(userName)) return '登录名需以字母开头，3-30 位'
      if (RESERVED_USERNAMES.indexOf(userName.toLowerCase()) !== -1) return '该登录名为保留字，请更换'
      if (password.length < 8 || password.length > 20) return '密码长度需为 8-20 位'
      if (/[<>"'|\\]/.test(password) || !/[a-zA-Z]/.test(password) || !/\d/.test(password)) {
        return '密码须同时包含字母和数字，且不含非法字符'
      }
      if (password !== confirmPassword) return '两次输入的密码不一致'
      return ''
    },
    async submitOnboarding() {
      if (this.submitting || !this.onboardingTicket) return
      if (this.$refs && this.$refs.completeForm && typeof this.$refs.completeForm.validate === 'function') {
        const ok = await new Promise(resolve => this.$refs.completeForm.validate(valid => resolve(valid)))
        if (!ok) return
      } else {
        const validationError = this.validateFormFields()
        if (validationError) {
          this.errorMessage = validationError
          return
        }
      }
      this.submitting = true
      this.errorMessage = ''
      try {
        const result = await this.request('/complete', {
          onboardingTicket: this.onboardingTicket,
          nickName: (this.form.nickName || '').trim(),
          phonenumber: (this.form.phonenumber || '').trim(),
          userName: (this.form.userName || '').trim(),
          password: this.form.password
        })
        if (typeof result.token === 'string' && result.token) {
          this.onboardingTicket = ''
          setToken(result.token)
          location.replace('/index')
          return
        }
        throw new Error('开通成功但未返回登录凭证，请前往登录页微信登录')
      } catch (err) {
        this.errorMessage = err.message || '提交失败，请检查资料后重试'
      } finally {
        this.submitting = false
      }
    }
  }
}
</script>

<style scoped>
.admin-invite-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px 16px;
  background: #f5f7fa;
  box-sizing: border-box;
}
.invite-card {
  width: 100%;
  max-width: 420px;
  padding: 28px 22px;
  background: #ffffff;
  border-radius: 12px;
  box-shadow: 0 6px 24px rgba(35, 39, 53, 0.08);
  box-sizing: border-box;
}
.invite-header {
  text-align: center;
  margin-bottom: 22px;
}
.invite-header h1 {
  margin: 0 0 8px;
  font-size: 22px;
  color: #232735;
}
.subtitle {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: #626b7b;
}
.status-box {
  padding: 28px 0;
  text-align: center;
  color: #626b7b;
}
.error-box {
  padding: 18px 14px;
  background: #fef0f0;
  border-radius: 8px;
  text-align: center;
}
.error-title {
  margin: 0 0 6px;
  font-weight: 600;
  color: #f56c6c;
}
.error-detail {
  margin: 0 0 14px;
  font-size: 14px;
  line-height: 1.6;
  color: #606266;
  overflow-wrap: anywhere;
}
.plain-link {
  color: #409eff;
  font-size: 14px;
  text-decoration: none;
}
.meta-list {
  margin: 0 0 20px;
  padding: 12px 14px;
  background: #f8fafc;
  border-radius: 8px;
}
.meta-row {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 6px 0;
  font-size: 14px;
}
.meta-row dt {
  color: #7c8596;
  flex-shrink: 0;
}
.meta-row dd {
  margin: 0;
  color: #232735;
  font-weight: 500;
  text-align: right;
  word-break: break-word;
}
.primary-btn {
  width: 100%;
  height: 44px;
  font-size: 15px;
  border-radius: 8px;
}
.qr-area {
  text-align: center;
}
.qr-area img {
  display: block;
  margin: 0 auto 12px;
  max-width: 100%;
  height: auto;
  border-radius: 8px;
}
.qr-tip {
  margin: 0;
  font-size: 14px;
  line-height: 1.6;
  color: #626b7b;
}
.form-alert {
  margin-bottom: 16px;
}
.complete-form >>> .el-form-item {
  margin-bottom: 16px;
}
.complete-form >>> .el-form-item__label {
  padding-bottom: 4px;
  line-height: 20px;
  font-weight: 500;
}
</style>
