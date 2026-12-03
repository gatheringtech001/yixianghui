import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import Vue from 'vue'
import compiler from 'vue-template-compiler'
import { isNewPublication, publicationIssues } from '../src/utils/listing-operations.mjs'

const source = readFileSync(new URL('../src/views/system/app_goods/index.vue', import.meta.url), 'utf8')
const { template, script } = compiler.parseComponent(source)
const writes = []
const context = {
  publicationIssues,
  addApp_goods: async payload => { writes.push(['add', payload]) },
  updateApp_goods: async payload => { writes.push(['edit', payload]) },
  Treeselect: {}, ListingPreview: {}, EducationSignupStatus: {}, TravelSkuTable: {}, publicationLabel: () => '',
  getApp_goods: async () => ({ data: {
    goodsId: 7, goodsName: '原商品', goodsType: 'education', status: '0',
    features: [{ sectionId: 'course_content', sectionName: '课程内容', content: '<p>原内容</p>' }],
    educationExt: { lessonCount: 6 }, optionList: []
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
  page.handleUpdate({ goodsId: 7 })
  await Promise.resolve()
  await page.$nextTick()
  page.editSection = 'content'
  page.activeFeatureTab = 'course_content'
  page.requestEditorClose()
  assert.equal(page.open, false)
  assert.equal(page.closePromptVisible, false)

  page.handleUpdate({ goodsId: 7 })
  await Promise.resolve()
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
  page.requestEditorClose()
  page.previewEditorChanges()
  assert.equal(page.closePromptVisible, false)
  assert.equal(page.previewVisible, false)
  assert.equal(page.editSection, 'pricing')
  assert.equal(page.open, true)
  assert.equal(page.form.goodsName, '仍在编辑')

  page.$refs.form.validate = callback => callback(true)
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
      educationExt: { courseTime: '周一9:15' }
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
