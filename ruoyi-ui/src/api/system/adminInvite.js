import request from '@/utils/request'

// 创建一次性微信管理员邀请链接
export function createAdminWechatInvite(data) {
  return request({
    url: '/system/admin-invites',
    method: 'post',
    data: data
  })
}

// 查询历史邀请记录
export function listAdminWechatInvites(query) {
  return request({
    url: '/system/admin-invites/list',
    method: 'get',
    params: query
  })
}

// 作废未使用的邀请
export function revokeAdminWechatInvite(inviteId) {
  return request({
    url: '/system/admin-invites/' + inviteId + '/revoke',
    method: 'put'
  })
}

// 查询当前管理员可授予的后台角色列表
export function listAssignableAdminRoles() {
  return request({
    url: '/system/admin-invites/roles',
    method: 'get'
  })
}

// 查询已绑定后台原生微信的用户ID列表
export function listAdminWechatBindings() {
  return request({
    url: '/system/admin-invites/bindings',
    method: 'get'
  })
}

// 查询由聚英管家托管的管理员用户ID列表
export function listGuanjiaManagedUsers() {
  return request({
    url: '/system/admin-invites/managed',
    method: 'get'
  })
}

// 解绑指定管理员的后台原生微信绑定
export function unbindAdminWechat(userId) {
  return request({
    url: '/system/admin-invites/bindings/' + userId,
    method: 'delete'
  })
}
