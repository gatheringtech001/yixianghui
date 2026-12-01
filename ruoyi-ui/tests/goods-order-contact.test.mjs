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
