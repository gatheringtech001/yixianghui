import test from 'node:test'
import assert from 'node:assert/strict'
import { todoLocation, todoDetailId, todoPaymentId } from '../src/utils/admin-todos.mjs'

test('each reminder links to its own native detail page without numeric coercion', () => {
  const id = '987654321098765432'
  for (const [kind, path] of Object.entries({
    afterSale: '/order/app_goods_order_after',
    consultant: '/customer/app_consultant'
  })) {
    const location = todoLocation({ kind, id })
    assert.deepEqual(location, { path, query: { todo: kind, todoId: id } })
    assert.equal(todoDetailId(location, kind), id)
    assert.equal(todoDetailId(location, 'unknown'), null)
    assert.equal(todoDetailId({ ...location, path: '/index' }, kind), null)
  }
})

test('payment reminders open an in-place receipt instead of a menu route', () => {
  const item = { kind: 'payment', id: '987654321098765432' }
  assert.equal(todoPaymentId(item), item.id)
  assert.equal(todoLocation(item), null)
  assert.equal(todoPaymentId({ ...item, id: '../890' }), null)
  assert.equal(todoPaymentId({ ...item, kind: 'afterSale' }), null)
})

test('ignores malformed and ambiguous links', () => {
  assert.equal(todoLocation({ kind: 'constructor', id: '18' }), null)
  for (const bad of [null, ['18', '19'], '../18', '0', '-1', '12345678901234567890', 18]) {
    assert.equal(todoLocation({ kind: 'payment', id: bad }), null)
  }
})

test('reminders appear only with matching list and detail access and an approval permission for consultant requests', async () => {
  const { canSeeAdminTodos } = await import('../src/utils/admin-todos.mjs')
  assert.equal(canSeeAdminTodos(['system:app_pay_log:list']), false)
  assert.equal(canSeeAdminTodos(['system:app_pay_log:list', 'system:app_pay_log:query']), true)
  assert.equal(canSeeAdminTodos(['system:app_consultant:list', 'system:app_consultant:query']), false)
  assert.equal(canSeeAdminTodos(['*:*:*']), true)
})
