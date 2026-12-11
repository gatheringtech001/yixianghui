import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import Vue from 'vue'
import compiler from 'vue-template-compiler'
import * as pricingHelpers from '../src/utils/goods-pricing.mjs'

const source = readFileSync(new URL('../src/views/system/app_goods/index.vue', import.meta.url), 'utf8')
const { script } = compiler.parseComponent(source)

async function editor() {
  const skuHelpers = await import('../src/views/system/app_goods/travel-sku.mjs')
  const writes = []
  const { data, computed, watch, methods } = vm.runInNewContext(
    script.content.replace(/^import .*$/gm, '').replace('export default', 'module.exports ='),
    {
      ...skuHelpers, ...pricingHelpers, module: {}, Treeselect: {}, ListingPreview: {}, EducationSignupStatus: {}, TravelSkuTable: {},
      publicationLabel: () => '',
      updateApp_goods: async payload => { writes.push(JSON.parse(JSON.stringify(payload))) }
    }
  )
  const page = new Vue({ data, computed, watch, methods: { ...methods, getList() {} } })
  page.form = { goodsId: 7, goodsType: 'hotel', isSku: 1 }
  page.$refs.form = page.$refs.skuForm = { validate: callback => callback(true) }
  page.$modal = {
    confirm: async () => {},
    msgSuccess() {},
    msgError: message => { throw new Error(message) }
  }
  return { page, writes }
}

function sku(id, parent = '0', type = '200', stock = 0) {
  return { skuId: id, parSkuId: parent, skuType: type, skuName: '测试 ' + id, stock, price: 200, status: '1' }
}

test('only new hotel SKU defaults to 999; editing an existing zero retains zero', async () => {
  const { page } = await editor()
  page.handleAddSku()
  assert.equal(page.currentSku.stock, 999)
  page.skuList = [sku(11)]
  page.handleEditSku(page.skuList[0])
  assert.equal(page.currentSku.stock, 0)
  page.form.goodsType = 'online'
  page.handleAddSku()
  assert.equal(page.currentSku.stock, undefined)
  page.$destroy()
})

test('inline inputs target draft rows and save siblings in the new order without moving across parents', async () => {
  const { page, writes } = await editor()
  page.skuList = [sku(11), sku(21, '11', '202'), sku(22, '11', '202'), sku(12), sku(23, '12', '202')]
  page.open = true
  page.editorBaseline = page.editorSnapshot()
  const { travelSkuRows, canMoveTravelSku } = await import('../src/views/system/app_goods/travel-sku.mjs')
  const rows = travelSkuRows(page.skuList)
  assert.ok(canMoveTravelSku(rows, 22, 21))
  assert.equal(canMoveTravelSku(rows, 22, 23), false)
  rows[2].sku.skuName = '新的套餐名'
  rows[2].sku.price = '125.5'
  page.moveSku(22, 21, false)
  page.moveSku(12, 11, false)
  page.moveSku(22, 23, false)
  page.requestEditorClose()
  assert.equal(page.closePromptVisible, true)
  page.commitForm()
  assert.deepEqual(writes[0].optionList.map(s => [s.skuId, s.parSkuId, s.sortOrder]), [
    [12, '0', 1], [23, '12', 2], [11, '0', 3], [22, '11', 4], [21, '11', 5]
  ])
  assert.equal(writes[0].optionList[3].skuName, '新的套餐名')
  assert.equal(writes[0].optionList[3].price, '125.5')
  assert.equal(writes[0].optionList[3].stock, 0)
  await Promise.resolve()
  page.$destroy()
})

test('deleting a persisted SKU queues only its ID; removing a temporary SKU does not ask the API to delete anything', async () => {
  const { page, writes } = await editor()
  page.skuList = [sku(11), sku('temp_21', '0', '201')]
  page.removeSku(page.skuList[0])
  await Promise.resolve()
  page.removeSku(page.skuList[0])
  await Promise.resolve()
  page.commitForm()
  assert.deepEqual(writes[0].optionList, [])
  assert.deepEqual(writes[0].removedSkuIds, [11])
  await Promise.resolve()
  page.$destroy()
})

test('new invalid inventory cannot be saved, while untouched legacy stock does not block unrelated edits', async () => {
  const { page, writes } = await editor()
  page.form.optionList = [sku(11, '0', '200', -1)]
  page.skuList = [{ ...page.form.optionList[0], skuName: '保留历史库存的规格' }]
  page.skuList[0].stock = '1.5'
  assert.throws(() => page.commitForm(), /库存须为非负整数/)
  assert.equal(page.editSection, 'pricing')
  assert.equal(writes.length, 0)
  page.skuList[0].stock = -1
  page.commitForm()
  assert.equal(writes[0].optionList[0].stock, -1)
  await Promise.resolve()
  page.$destroy()
})
