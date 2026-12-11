import test from 'node:test'
import assert from 'node:assert/strict'
import { orderContactLine } from '../src/utils/goods-order-filters.mjs'

test('shows saved nickname, name and both complete numbers in one line', () => {
  assert.deepEqual(orderContactLine({
    miniProgramNickname: '小蓝', contactName: '测试联系人',
    buyerPhone: '13800000000', contactPhone: '13900000000'
  }), [
    { label: '小程序昵称', value: '小蓝' }, { label: '订单联系人', value: '测试联系人' },
    { label: '账号手机号', value: '13800000000' }, { label: '联系电话', value: '13900000000' }
  ])
})

test('deduplicates equivalent names and phone formats; falls back to the order delivery contact', () => {
  assert.deepEqual(orderContactLine({
    miniProgramNickname: '测试同名', buyerPhone: '+86 138-0000-0000',
    addressInfo: { linkPerson: ' 测试同名 ', linkMobile: '13800000000' }
  }), [{ label: '小程序昵称', value: '测试同名' }, { label: '手机号', value: '13800000000' }])
  assert.deepEqual(orderContactLine({ userId: 7 }), [])
  assert.deepEqual(orderContactLine({ buyerPhone: '138****0000', contactPhone: '13800000000' }),
    [{ label: '手机号', value: '13800000000' }])
})

test('order and refund details render the same contact block before any refund actions', async () => {
  const { readFile } = await import('node:fs/promises')
  const read = path => readFile(new URL(path, import.meta.url), 'utf8')
  const orderView = await read('../src/views/system/app_goods_order/index.vue')
  const refundView = await read('../src/views/system/app_goods_order_after/index.vue')
  assert.match(orderView, /<el-dialog title="订单详情"[^>]+width="min\(600px, calc\(100vw - 24px\)\)"/)
  assert.match(refundView, /width="min\(640px, calc\(100vw - 24px\)\)"/)
  assert.match(orderView, /<order-contact-details :order="orderDetail"\s*\/>/)
  assert.match(refundView, /<order-contact-details :order="selrow"[^>]*\/>[\s\S]*?<el-button[^>]+@click="approveAudit/)
  const component = await read('../src/components/OrderContactDetails/index.vue')
  assert.match(component, /<dl[^>]+class="order-contact-line"[\s\S]*?<dt>\{\{ item\.label \}\}<\/dt>\s*<dd[^>]*>\{\{ item\.value \}\}<\/dd>[\s\S]*?<\/dl>/)
})
