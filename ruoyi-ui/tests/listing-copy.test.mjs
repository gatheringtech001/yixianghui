import test from 'node:test'
import assert from 'node:assert/strict'
import { createListingCopy, submitListingCopy } from '../src/utils/listing-copy.mjs'

test('goods copy preserves reusable fields but rekeys the entire SKU/option graph and strips history', () => {
  const source = {
    id: 1, goodsId: 8, goodsName: '原创旅居', deptId: 2, categoryId: 3, status: '1', goodsType: 'hotel',
    goodsCover: '/profile/cover.jpg', goodsImages: ['/profile/banner.jpg'], content: '<img src="/profile/cover.jpg">',
    isSku: 1, stock: 9, vipPrice: 80, attrValues: '{"travelBase":{}}', saleCount: 78, viewCount: 122,
    createBy: 'original', updateTime: '2026-01-01', externalId: 'external', removedSkuIds: [12],
    optionList: [
      { skuId: 12, goodsId: 8, parSkuId: '11', skuName: '套餐', skuType: '202', skuCode: 'old-code',
        stock: 4, saleNum: 5, validTime: '2027-01-01', options: [
          { optionId: 90, skuId: 12, goodsId: 8, optionName: '价格', optionType: '302', optionValue: '899', optionParam: 'opaque' }
        ] },
      { skuId: 11, goodsId: 8, parSkuId: '0', skuName: '房型', skuType: '200', stockUnit: '间' }
    ],
    features: [{ id: 10, goodsId: 8, sectionId: 'catalog_base', sectionName: '基地概况', content: '<p>近地铁</p>', minContentLength: 73 }]
  }
  const draft = createListingCopy('goods', source)
  assert.equal(draft.goodsName, '原创旅居 - 副本')
  assert.equal(draft.status, '0')
  assert.equal(draft.deptId, 2)
  assert.equal(draft.categoryId, 3)
  assert.equal(draft.vipPrice, 80)
  assert.equal(draft.goodsCover, source.goodsCover)
  assert.equal(draft.content, source.content)
  assert.equal(draft.attrValues, source.attrValues)
  assert.equal(draft.saleCount, 0)
  assert.equal(draft.viewCount, 0)
  for (const key of ['id', 'goodsId', 'createBy', 'updateTime', 'externalId', 'removedSkuIds']) assert.ok(!(key in draft))
  const [pkg, room] = draft.optionList
  assert.match(pkg.skuId, /^temp_/)
  assert.equal(pkg.parSkuId, room.skuId)
  assert.equal(room.parSkuId, 0)
  assert.equal(pkg.stock, 4)
  assert.equal(pkg.saleNum, 0)
  assert.equal(pkg.validTime, '2027-01-01')
  assert.ok(!('skuCode' in pkg) && !('goodsId' in pkg))
  assert.match(pkg.options[0].optionId, /^temp_/)
  assert.equal(pkg.options[0].optionParam, 'opaque')
  assert.ok(!('skuId' in pkg.options[0]) && !('goodsId' in pkg.options[0]))
  assert.deepEqual(draft.features[0], { sectionId: 'catalog_base', sectionName: '基地概况', content: '<p>近地铁</p>', minContentLength: 73 })
  draft.goodsImages.splice(0, 1)
  pkg.options[0].optionValue = '999'
  assert.equal(source.goodsImages.length, 1)
  assert.equal(source.optionList[0].options[0].optionValue, '899')
})

test('copy rejects a SKU pointing outside the fetched listing instead of retaining its original parent ID', () => {
  assert.throws(() => createListingCopy('goods', { optionList: [{ skuId: 98, parSkuId: 73 }] }), /父级/)
})

test('course keeps configuration and dates, not manual closure, registration totals or row identity', () => {
  const draft = createListingCopy('goods', {
    goodsName: '书法', goodsType: 'education', paidSignupCount: 50,
    educationExt: { extId: 4, goodsId: 5, teacherName: '讲师', signupEnd: '2027-02-03', signupClosed: true, signupPhase: 'closed', classSizeMax: 0 }
  })
  assert.deepEqual(draft.educationExt, { teacherName: '讲师', signupEnd: '2027-02-03', classSizeMax: 0 })
  assert.ok(!('paidSignupCount' in draft))
})

test('paid activity resets signups and views; member card requires a new key', () => {
  const activity = createListingCopy('activity', { activityId: 2, activityName: '活动', status: '1', signCount: 90, viewCount: 100, maxCount: 12, isFree: 0, vipPrice: 35, content: '<p>活动介绍</p>' })
  assert.deepEqual(activity, {
    activityName: '活动 - 副本', maxCount: 12, isFree: 0, vipPrice: 35, content: '<p>活动介绍</p>', status: '0', signCount: 0, viewCount: 0
  })
  const card = createListingCopy('card', { cardId: 6, cardName: '💡'.repeat(100), cardKey: 'vip1', status: '1', discountType: 'vip', price: 200, expiration: 365 })
  assert.equal(Array.from(card.cardName).length, 100)
  assert.match(card.cardName, / - 副本$/)
  assert.equal(card.cardKey, '')
  assert.equal(card.price, 200)
  assert.equal(card.expiration, 365)
  assert.equal(card.discountType, 'vip')
  assert.equal(card.status, '0')
  assert.ok(!('cardId' in card))
})

test('one-seat source requires explicit capacity on course copy, while a normal capacity stays intact', () => {
  const source = { goodsType: 'education', price: 300, educationExt: { classSizeMax: 1 } }
  const draft = createListingCopy('goods', source)
  assert.equal(draft.vipPrice, 300)
  assert.equal(draft.educationExt.classSizeMax, null)
  assert.equal(source.educationExt.classSizeMax, 1)
  assert.equal(createListingCopy('goods', {
    ...source, vipPrice: 280, educationExt: { classSizeMax: 20 }
  }).vipPrice, 280)
  assert.equal(createListingCopy('goods', {
    ...source, educationExt: { classSizeMax: 20 }
  }).educationExt.classSizeMax, 20)
  assert.equal(createListingCopy('goods', { goodsType: 'hotel', isSku: 1, price: 300 }).vipPrice, undefined)
})

test('copy submit is always POST, strips DB identities again, and preserves an explicit publish choice', async () => {
  const calls = []
  const add = async (payload) => calls.push(payload)
  await submitListingCopy('goods', {
    goodsId: 8, status: '1', goodsName: 'same name', removedSkuIds: [12],
    optionList: [{ skuId: 12, goodsId: 8, tmpSkuId: 'temp_copy_sku_1', parSkuId: null, tmpParSkuId: 'temp_copy_sku_2', options: [{ skuId: 12, optionId: 15, goodsId: 8, optionValue: 33 }] }],
    educationExt: { extId: 2, goodsId: 8, lessonCount: 6 },
    features: [{ id: 2, goodsId: 8, sectionId: 'basic', minContentLength: 3 }]
  }, add)
  assert.deepEqual(calls, [{
    goodsName: 'same name', status: '1',
    optionList: [{ tmpSkuId: 'temp_copy_sku_1', tmpParSkuId: 'temp_copy_sku_2', options: [{ optionValue: 33 }] }],
    educationExt: { lessonCount: 6 },
    features: [{ sectionId: 'basic', minContentLength: 3 }]
  }])
})
