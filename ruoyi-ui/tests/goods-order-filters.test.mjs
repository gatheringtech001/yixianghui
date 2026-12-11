import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { goodsOrderQuery, resetGoodsOrderQuery, orderServices, orderEducationSubjects, orderBusinessLabel } from '../src/utils/goods-order-filters.mjs'
import { exportQuery } from '../src/utils/guanjia.mjs'
const categories = [
  { categoryId: 25, parentId: 0, categoryName: '全国旅居', status: '1' },
  { categoryId: 33, parentId: 0, categoryName: '云野好物', status: '1' },
  { categoryId: 58, parentId: 0, categoryName: '老年教育', status: '1' },
  { categoryId: 32, parentId: 0, categoryName: ' 聚会活动', status: '1', linkType: 'activity' },
  { categoryId: 57, parentId: 0, categoryName: '芳华学院', status: '0' },
  { categoryId: 63, parentId: 58, categoryName: '形象生活', status: '1' },
  { categoryId: 64, parentId: 63, categoryName: '历史子分类', status: '0' }
]
const entries = orderServices(categories)
test('business names follow current mini-program, not legacy type labels', () => {
  assert.deepEqual(entries.map(e => e.label), ['全国旅居', '聚会活动', '芳华学院', '云南好物'])
  const mini = readFileSync(new URL('../../shop-mnp/pages/classify/classify.vue', import.meta.url), 'utf8')
  entries.forEach(e => assert.ok(mini.includes(`<text>${e.label}</text>`)))
  assert.equal(entries.find(e => e.scope === 'education').categoryId, 58)
  assert.equal(entries.find(e => e.scope === 'activity').activity, true)
})
test('business filters use category hierarchy and never constrain legacy goods type', () => {
  assert.deepEqual(goodsOrderQuery({ businessType: 'travel', goodsType: 'training', categoryId: null }, 'education', entries), { businessType: null, goodsType: null, categoryId: 58 })
  assert.equal(goodsOrderQuery({}, 'hotel', entries).categoryId, 25)
  assert.equal(goodsOrderQuery({}, 'retail', entries).categoryId, 33)
  assert.equal(goodsOrderQuery({}, 'unknown', entries).categoryId, -1)
  assert.equal(goodsOrderQuery({}, 'education', []).categoryId, -1)
})
test('all orders include unclassified and historical data without a type filter', () => {
  assert.deepEqual(goodsOrderQuery({ goodsType: 'hotel', categoryId: null }), { businessType: null, goodsType: null, categoryId: null })
})
test('subcategory, payment and export retain identical filters without mutation', () => {
  const query = { pageNum: 3, pageSize: 10, categoryId: 63, payStatus: '0', orderNo: 'synthetic' }
  const before = { ...query }
  const filtered = goodsOrderQuery(query, 'education', entries)
  assert.deepEqual(exportQuery(filtered), { categoryId: 63, payStatus: '0', orderNo: 'synthetic', businessType: null, goodsType: null })
  assert.deepEqual(query, before)
})
test('classification uses category ancestry even for mixed or missing legacy type codes', () => {
  assert.equal(orderBusinessLabel({ categoryId: 64, goodsType: 'training' }, categories), '芳华学院')
  assert.equal(orderBusinessLabel({ categoryId: 33 }, categories), '云南好物')
  assert.equal(orderBusinessLabel({ categoryId: 999, goodsType: 'education' }, categories), '其他商品')
  assert.equal(orderBusinessLabel({}, categories), '未分类')
  assert.equal(orderBusinessLabel({ categoryId: 1 }, [{ categoryId: 1, parentId: 1 }]), '其他商品')
})
test('tab changes and reset clear hidden filters and preserve page size', () => {
  const query = { pageNum: 5, pageSize: 20, categoryId: 63, channel: 'test', travelStatus: '1', isCash: '1', goodsType: 'hotel' }
  assert.deepEqual(resetGoodsOrderQuery(query), { pageNum: 1, pageSize: 20, categoryId: null, channel: null, travelStatus: null, isCash: null, goodsType: null })
  assert.equal(query.pageNum, 5)
})

test('all-order dates use server-side creation-date bounds for list and export and clear on reset', () => {
  const query = { pageNum: 2, orderNo: 'synthetic', createdRange: ['2026-11-25', '2026-11-27'] }
  const filtered = goodsOrderQuery(query, 'all', entries)
  assert.deepEqual(filtered.params, { createdFrom: '2026-11-25', createdThrough: '2026-11-27' })
  assert.equal(filtered.createdRange, undefined)
  assert.deepEqual(exportQuery(filtered).params, filtered.params)
  assert.equal(filtered.orderNo, 'synthetic')
  assert.equal(goodsOrderQuery(query, 'education', entries).params, undefined)
  assert.equal(goodsOrderQuery(resetGoodsOrderQuery(query), 'all', entries).params, undefined)
  const view = readFileSync(new URL('../src/views/system/app_goods_order/index.vue', import.meta.url), 'utf8')
  assert.match(view, /label="筛选日期"[\s\S]*?v-model="queryParams.createdRange"[\s\S]*?type="daterange"/)
  assert.match(view, /system:app_goods_order:query[^>]*@click="handleDetail\(scope.row\)"[^>]*>详情/)
})

test('product keyword is trimmed, combined with date and included for export; clear resets it', () => {
  const view = readFileSync(new URL('../src/views/system/app_goods_order/index.vue', import.meta.url), 'utf8')
  const query = { goodsName: '  舞蹈%_  ', categoryId: null, createdRange: ['2026-11-25', '2026-11-27'] }
  const filters = goodsOrderQuery(query, 'all', entries)
  assert.equal(filters.goodsName, '舞蹈%_')
  assert.equal(filters.params.createdFrom, '2026-11-25')
  assert.equal(exportQuery(filters).goodsName, '舞蹈%_')
  assert.equal(goodsOrderQuery(query, 'education', entries).goodsName, '舞蹈%_')
  assert.equal(goodsOrderQuery(query, 'education', entries).categoryId, 58)
  assert.equal(resetGoodsOrderQuery(query).goodsName, null)
  assert.ok(!goodsOrderQuery({ goodsName: '   ' }).goodsName)
  assert.match(view, /label="关键词"[^>]*prop="goodsName"[\s\S]*?v-model="queryParams.goodsName"[^>]*@keyup.enter.native="handleQuery"/)
})

test('education subjects match enabled direct course categories in catalog order', () => {
  const calligraphy = { categoryId: 59, parentId: '58', categoryName: '书画艺术', status: 1 }
  const life = categories.find(item => item.categoryId === 63)
  const rows = [
    { categoryId: 90, parentId: 25, categoryName: '旅居', status: '1' },
    ...categories,
    { categoryId: 91, parentId: 63, categoryName: '下级课程', status: '1' },
    { categoryId: 92, parentId: 58, categoryName: '停用科目', status: '0' },
    calligraphy
  ]
  assert.deepEqual(orderEducationSubjects(rows, entries), [life, calligraphy])
  assert.deepEqual(orderEducationSubjects(rows, orderServices([])), [])
})

test('education subject is scoped to its tab and clearing restores all education orders', () => {
  const view = readFileSync(new URL('../src/views/system/app_goods_order/index.vue', import.meta.url), 'utf8')
  assert.match(view, /v-if="orderScope === 'education'" label="科目"[\s\S]*?<el-select v-model="queryParams.categoryId"[^>]*clearable[^>]*@change="handleQuery"[\s\S]*?v-for="subject in educationSubjects"[\s\S]*?:value="subject.categoryId"/)
  assert.match(view, /v-else-if="orderScope !== 'activity'" label="商品分类" prop="categoryId"/)
  const query = { pageNum: 2, categoryId: 63, goodsName: '测试', payStatus: '0' }
  assert.equal(exportQuery(goodsOrderQuery(query, 'education', entries)).categoryId, 63)
  assert.equal(goodsOrderQuery({ ...query, categoryId: '' }, 'education', entries).categoryId, 58)
  assert.equal(goodsOrderQuery(resetGoodsOrderQuery(query), 'education', entries).categoryId, 58)
  assert.equal(goodsOrderQuery(resetGoodsOrderQuery(query), 'hotel', entries).categoryId, 25)
})

test('activity is an in-page scope using the common filters without a product category', () => {
  const view = readFileSync(new URL('../src/views/system/app_goods_order/index.vue', import.meta.url), 'utf8')
  const query = { goodsName: '  合成活动  ', payStatus: '0', createdRange: ['2026-11-25', '2026-11-27'] }
  const filters = goodsOrderQuery(query, 'activity', entries)
  assert.equal(filters.categoryId, null)
  assert.equal(filters.activityOnly, true)
  assert.equal(filters.goodsName, '合成活动')
  assert.equal(exportQuery(filters).params.createdFrom, '2026-11-25')
  assert.equal(orderBusinessLabel({ orderId: 7, orderSource: 'activity' }, categories), '聚会活动')
  assert.doesNotMatch(view, /\$router\.push\(entry\.route\)/)
  assert.match(view, /:selectable="canSelectGoodsOrder"/)
})
