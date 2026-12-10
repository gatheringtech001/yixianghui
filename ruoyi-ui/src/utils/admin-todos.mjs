const paths = new Map([
  ['afterSale', '/order/app_goods_order_after'],
  ['consultant', '/customer/app_consultant']
])

function isId(id) { return typeof id === 'string' && /^[1-9]\d{0,18}$/.test(id) }

export function todoPaymentId(item) {
  return item.kind === 'payment' && isId(item.id) ? item.id : null
}

export function todoLocation(item) {
  const path = paths.get(item.kind)
  return path && isId(item.id) ? { path, query: { todo: item.kind, todoId: item.id } } : null
}

export function todoDetailId(route, kind) {
  const { todo, todoId } = route.query || {}
  return paths.has(kind) && route.path === paths.get(kind) && todo === kind && isId(todoId) ? todoId : null
}

export function canSeeAdminTodos(permissions = []) {
  return permissions.includes('*:*:*') ||
    ['app_pay_log', 'app_goods_order_after', 'app_consultant'].some(part => {
      const prefix = 'system:' + part + ':'
      return permissions.includes(prefix + 'list') && permissions.includes(prefix + 'query') &&
        (part !== 'app_consultant' || permissions.includes(prefix + 'edit'))
    })
}
