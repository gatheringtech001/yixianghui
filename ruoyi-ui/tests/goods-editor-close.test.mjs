import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import Vue from 'vue'
import compiler from 'vue-template-compiler'
import { createListingCopy, submitListingCopy } from '../src/utils/listing-copy.mjs'
import * as pricingHelpers from '../src/utils/goods-pricing.mjs'
import { travelSkuRows, travelSkuValidation } from '../src/views/system/app_goods/travel-sku.mjs'
import { isNewPublication, publicationIssues } from '../src/utils/listing-operations.mjs'

const source = readFileSync(new URL('../src/views/system/app_goods/index.vue', import.meta.url), 'utf8')
const { template, script } = compiler.parseComponent(source)
const writes = []
const context = {
  publicationIssues, createListingCopy, submitListingCopy, travelSkuRows, travelSkuValidation, ...pricingHelpers,
  addApp_goods: async payload => { writes.push(['add', payload]) },
  updateApp_goods: async payload => { writes.push(['edit', payload]) },
  Treeselect: {}, ListingPreview: {}, EducationSignupStatus: {}, TravelSkuTable: {}, publicationLabel: () => '',
  getApp_goods: async id => ({ data: id === 8 ? {
    goodsId: 8, goodsName: '旅居基地', goodsType: 'hotel', status: '1', isSku: 1,
    deptId: 5, categoryId: 6, goodsCover: '/cover.jpg', goodsImages: '/cover.jpg,/scenery.jpg',
    features: [{ id: 20, sectionId: 'catalog_base', sectionName: '基地概况', content: '<img src="/scenery.jpg">', minContentLength: 73 }],
    optionList: [
      { skuId: 10, goodsId: 8, skuName: '房型', skuType: '200', status: '1', price: 200, stock: 0 },
      { skuId: 11, goodsId: 8, parSkuId: '10', skuName: '套餐', skuType: '202', status: '1', options: [
        { optionId: 12, goodsId: 8, skuId: 11, optionType: '302', optionValue: '500' }
      ] }
    ]
  } : {
    goodsId: 7, goodsName: '原商品', goodsType: 'education', price: 250, status: '0',
    features: [{ sectionId: 'course_content', sectionName: '课程内容', content: '<p>原内容</p>' }],
    educationExt: { lessonCount: 6, classSizeMax: 20 }, optionList: []
  } }),
  isNewPublication
}
const options = script.content.replace(/^import .*$/gm, '').replace('export default', 'module.exports =')
const { data, computed, methods, watch } = vm.runInNewContext(options, { ...context, module: {} })

function editor() {
  return new Vue({ data, computed, watch, methods: { ...methods,
    resetForm() {}, getCategoryTreeselect() {}, getDeptTreeselect() {}, getList() {}
  } })
}

test('editor routes the dialog close hook and footer cancel to the same guard', () => {
  const openingTag = template.content.match(/<el-dialog[^>]*custom-class="listing-editor"[^>]*>/)[0]
  assert.match(openingTag, /:before-close="requestEditorClose"/)
  assert.match(openingTag, /:close-on-press-escape="!saving"/)
  assert.match(template.content, /@click="requestEditorClose">取消/)
})

test('new product: clean closes immediately, dirty stays open until explicitly discarded', async () => {
  const page = editor()
  page.handleAdd()
  await page.$nextTick()
  page.requestEditorClose()
  assert.equal(page.open, false)
  assert.equal(page.closePromptVisible, false)

  page.handleAdd()
  await page.$nextTick()
  page.form.goodsName = '未保存的新商品'
  page.requestEditorClose()
  page.requestEditorClose()
  assert.equal(page.open, true)
  assert.equal(page.closePromptVisible, true)
  page.closePromptVisible = false // Esc, X or 继续编辑 close only the prompt
  assert.equal(page.form.goodsName, '未保存的新商品')
  page.requestEditorClose()
  page.discardEditorChanges()
  assert.equal(page.open, false)
  assert.equal(page.closePromptVisible, false)

  page.handleAdd()
  await page.$nextTick()
  assert.equal(page.form.goodsName, null)
  page.form.goodsName = '改过'
  page.form.goodsName = ''
  page.form.content = '<p><br></p>'
  page.requestEditorClose()
  assert.equal(page.open, false)
  page.$destroy()
})

test('editing compares initialized values, not the current tab; nested edits are protected', async () => {
  const page = editor()
  await page.handleUpdate({ goodsId: 7 })
  await page.$nextTick()
  page.editSection = 'content'
  page.activeFeatureTab = 'course_content'
  page.requestEditorClose()
  assert.equal(page.open, false)
  assert.equal(page.closePromptVisible, false)

  await page.handleUpdate({ goodsId: 7 })
  await page.$nextTick()
  page.form.educationExt.lessonCount = 8
  page.requestEditorClose()
  assert.equal(page.closePromptVisible, true)
  page.closePromptVisible = false
  page.form.educationExt.lessonCount = 6
  page.form.features.course_content = '<p>课程更新</p>'
  page.requestEditorClose()
  assert.equal(page.closePromptVisible, true)
  page.closePromptVisible = false
  page.form.features.course_content = '<p>原内容</p>'
  page.skuList.push({ skuId: 21, options: [{ optionValue: '新规格' }] })
  page.requestEditorClose()
  assert.equal(page.closePromptVisible, true)
  page.$destroy()
})

test('saving from the prompt uses existing validation/preview and never closes the editor', async () => {
  const page = editor()
  page.handleAdd()
  await page.$nextTick()
  page.form.goodsName = '仍在编辑'
  page.saving = true
  page.requestEditorClose()
  assert.equal(page.closePromptVisible, false)
  page.saving = false
  page.$refs.form = { validate: callback => callback(false, { price: [] }) }
  page.$modal = { msgError() {} }
  page.requestEditorClose()
  page.previewEditorChanges()
  assert.equal(page.closePromptVisible, false)
  assert.equal(page.previewVisible, false)
  assert.equal(page.editSection, 'pricing')
  assert.equal(page.open, true)
  assert.equal(page.form.goodsName, '仍在编辑')

  page.$refs.form.validate = callback => callback(true)
  Object.assign(page.form, { isSku: 0, price: 200 })
  page.requestEditorClose()
  page.previewEditorChanges()
  assert.equal(page.closePromptVisible, false)
  assert.equal(page.previewConfirmable, true)
  assert.equal(page.previewVisible, true)
  page.requestEditorClose()
  assert.equal(page.closePromptVisible, false)
  assert.equal(page.open, true)
  page.$destroy()
})


test('repeated course copy goes through preview and reaches both save paths unchanged', async () => {
  const page = editor()
  const copy = '<p>上课时间：周一9:15；本课程仅用于验证重复文案的保存。</p>'
  const warnings = []
  page.$message = { warning: message => warnings.push(message) }
  page.$modal = { msgSuccess() {} }
  page.$refs.form = { validate: callback => callback(true) }
  for (const [action, goodsId, status] of [['add', null, '0'], ['edit', 7, '1']]) {
    page.form = {
      goodsId, status, goodsType: 'education', goodsName: '测试课程',
      goodsCover: '/cover.jpg', deptId: 105, categoryId: 63, price: 250, stock: 5,
      content: copy, description: '上课时间：周一9:15', features: { course_content: copy },
      educationExt: { courseTime: '周一9:15', classSizeMax: 20 }
    }
    page.initialPublicationStatus = '0'
    page.featureTabs = [{ key: 'course_content', label: '课程内容' }]
    page.preparePreview()
    assert.equal(page.previewVisible, true, 'repeated copy must not block preview')
    assert.equal(page.previewConfirmable, true)
    assert.equal(page.previewSections.filter(section => section.content === copy).length, 2)
    page.commitForm()
    const [savedAction, payload] = writes.at(-1)
    assert.equal(savedAction, action)
    assert.equal(payload.content, copy)
    assert.equal(payload.description, page.form.description)
    assert.equal(payload.features[0].content, copy)
    assert.equal(payload.educationExt.courseTime, page.form.educationExt.courseTime)
    await new Promise(resolve => setImmediate(resolve))
  }
  assert.deepEqual(warnings, [])
  page.$destroy()
})

test('education copy uses detail, opens clean, discards without saving, then publishes via add only', async () => {
  const page = editor()
  page.$auth = { hasPermiAnd: keys => keys.every(key => ['system:app_goods:add', 'system:app_goods:query'].includes(key)) }
  page.$modal = { msgSuccess() {}, msgError(message) { assert.fail(message) } }
  const before = writes.length
  await page.handleCopy({ goodsId: 7 })
  await page.$nextTick()
  assert.equal(page.title, '复制商品')
  assert.equal(page.form.goodsName, '原商品 - 副本')
  assert.equal(page.form.educationExt.lessonCount, 6)
  assert.equal(page.form.features.course_content, '<p>原内容</p>')
  page.requestEditorClose()
  assert.equal(page.open, false)
  await page.handleCopy({ goodsId: 7 })
  await page.$nextTick()
  page.form.educationExt.lessonCount = 9
  page.requestEditorClose()
  assert.equal(page.closePromptVisible, true)
  page.discardEditorChanges()
  assert.equal(writes.length, before)

  await page.handleCopy({ goodsId: 7 })
  await page.$nextTick()
  page.$refs.form = { validate: callback => callback(true) }
  Object.assign(page.form, { goodsId: 7, status: '1' })
  page.commitForm()
  const [action, payload] = writes.at(-1)
  assert.equal(action, 'add')
  assert.ok(!('goodsId' in payload))
  assert.equal(payload.status, '1')
  assert.equal(payload.educationExt.lessonCount, 6)
  await new Promise(resolve => setImmediate(resolve))
  page.$destroy()
})

test('hotel copy reuses the travel table and feature editors, then saves the rekeyed graph', async () => {
  const page = editor()
  page.$auth = { hasPermiAnd: () => true }
  page.$modal = { msgSuccess() {}, msgError(message) { assert.fail(message) } }
  page.$message = { warning(message) { assert.fail(message) } }
  page.$refs.form = { validate: callback => callback(true) }
  assert.equal((template.content.match(/@click="handleCopy\(row\)"/g) || []).length, 2)
  await page.handleCopy({ goodsId: 8 })
  await page.$nextTick()
  assert.equal(page.isTravelSkuEditor, true)
  assert.equal(page.skuList.length, 2)
  assert.equal(page.skuList[1].parSkuId, page.skuList[0].skuId)
  assert.equal(page.form.features.catalog_base, '<img src="/scenery.jpg">')
  page.form.goodsImages = '/cover.jpg'
  page.form.status = '1'
  page.skuList[1].options[0].optionValue = '600'
  page.preparePreview()
  assert.equal(page.previewVisible, true)
  page.commitForm()
  const [action, payload] = writes.at(-1)
  assert.equal(action, 'add')
  assert.equal(payload.goodsImages, '/cover.jpg')
  assert.equal(payload.deptId, 5)
  assert.equal(payload.categoryId, 6)
  assert.equal(payload.features[0].minContentLength, 73)
  const [room, pkg] = payload.optionList
  assert.equal(pkg.tmpParSkuId, room.tmpSkuId)
  assert.ok(!('skuId' in pkg) && !('parSkuId' in pkg) && !('goodsId' in pkg))
  assert.deepEqual(pkg.options, [{ optionType: '302', optionValue: '600' }])
  await new Promise(resolve => setImmediate(resolve))
  page.$destroy()
})

test('new, edit and copy require positive price before preview or save', async () => {
  for (const mode of ['add', 'edit', 'copy']) {
    const page = editor()
    const errors = []
    const before = writes.length
    page.$auth = { hasPermiAnd: () => true }
    page.$modal = { msgError: message => errors.push(message), msgSuccess() {} }
    page.$refs.form = { validate: callback => callback(true) }
    if (mode === 'add') page.handleAdd()
    if (mode === 'edit') await page.handleUpdate({ goodsId: 7 })
    if (mode === 'copy') await page.handleCopy({ goodsId: 7 })
    page.form.isSku = 0
    for (const invalid of [null, '  ', 0, -50, 'Infinity', '无价']) {
      page.form.price = invalid
      page.preparePreview()
      page.commitForm()
      assert.equal(page.editSection, 'pricing')
      assert.equal(page.previewVisible, false)
      assert.match(errors.at(-1), /价格/)
      assert.equal(writes.length, before)
    }
    page.$destroy()
  }
})

test('new editor tracks automatic VIP price and retains a manually different positive price', async () => {
  const page = editor()
  page.handleAdd()
  await page.$nextTick()
  page.handlePriceInput('300.00')
  assert.equal(page.form.vipPrice, '300.00')
  page.handlePriceInput('350')
  assert.equal(page.form.vipPrice, '350')
  page.handleVipPriceInput('400')
  page.handlePriceInput('400')
  page.handlePriceInput('450')
  assert.equal(page.form.vipPrice, '400')
  page.handleVipPriceInput('')
  page.$refs.form = { validate: callback => callback(true) }
  page.$modal = { msgSuccess() {}, msgError(message) { assert.fail(message) } }
  page.preparePreview()
  assert.equal(page.form.vipPrice, '450')
  page.commitForm()
  assert.equal(writes.at(-1)[1].vipPrice, '450')
  await new Promise(resolve => setImmediate(resolve))
  page.$destroy()
})

test('legacy edit and copy visibly default VIP price before the clean snapshot', async () => {
  for (const mode of ['edit', 'copy']) {
    const page = editor()
    page.$auth = { hasPermiAnd: () => true }
    await (mode === 'edit' ? page.handleUpdate({ goodsId: 7 }) : page.handleCopy({ goodsId: 7 }))
    await page.$nextTick()
    assert.equal(page.form.vipPrice, 250)
    page.requestEditorClose()
    assert.equal(page.open, false)
    page.$destroy()
  }
})

test('new courses start with blank capacity and the editor cannot silently clamp it to one', async () => {
  const page = editor()
  const errors = []
  page.$refs.form = { validate: callback => callback(true) }
  page.$modal = { msgError: message => errors.push(message) }
  page.handleAdd()
  page.form.goodsType = 'education'
  await page.$nextTick()
  assert.equal(page.form.educationExt.classSizeMax, null)
  const inputTag = template.content.match(/<el-input [^>]*v-model.number="form.educationExt.classSizeMax"[^>]+>/)
  assert.ok(inputTag, 'no Element el-input-number min clamp on the course limit')
  page.form.price = 300
  page.form.educationExt.classSizeMin = 5
  for (const invalid of [null, 0, -1, 4, 5.2]) {
    page.form.educationExt.classSizeMax = invalid
    page.preparePreview()
    assert.equal(page.previewVisible, false)
    assert.match(errors.at(-1), /班级上限/)
  }
  page.form.educationExt.classSizeMax = 5
  page.preparePreview()
  assert.equal(page.previewVisible, true)
  page.$destroy()
})
