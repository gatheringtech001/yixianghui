import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import Vue from 'vue'
import compiler from 'vue-template-compiler'
import { createListingCopy, submitListingCopy } from '../src/utils/listing-copy.mjs'
import { publicationIssues, publicationLabel, treeLabel, isNewPublication } from '../src/utils/listing-operations.mjs'

function setup(kind, detail, permissions = ['query', 'add']) {
  const file = new URL(`../src/views/system/app_${kind}/index.vue`, import.meta.url)
  const { template, script } = compiler.parseComponent(readFileSync(file, 'utf8'))
  const requests = []
  const ctx = {
    module: {}, ListingPreview: {}, Treeselect: {}, createListingCopy, submitListingCopy,
    publicationIssues, publicationLabel, treeLabel, isNewPublication,
    [`getApp_${kind}`]: async id => { requests.push(['GET', id]); return { data: detail } },
    [`addApp_${kind}`]: async data => { requests.push(['POST', data]) },
    [`updateApp_${kind}`]: async data => { requests.push(['PUT', data]) }
  }
  const src = script.content.replace(/^import .*$/gm, '').replace('export default', 'module.exports =')
  const { data, computed, methods = {} } = vm.runInNewContext(src, ctx)
  const page = new Vue({ data, computed, methods: {
    ...methods, getList() {}, resetForm() {}, getDeptTreeselect() {}, getTreeselect() {}
  } })
  page.$auth = { hasPermiAnd: keys => keys.every(key => permissions.some(perm => key === `system:app_${kind}:${perm}`)) }
  page.$modal = { msgSuccess() {}, msgError(message) { assert.fail(message) } }
  page.$refs.form = { validate: callback => callback(true), clearValidate() {} }
  return { page, requests, template: template.content }
}

test('paid activity copies the detail into both viewports; cancel writes nothing; publish is POST', async () => {
  const detail = { activityId: 5, activityName: '原活动', deptId: 2, categoryId: 1, status: '1', isFree: 0, price: 50, vipPrice: 30, signCount: 7 }
  const { page, requests, template } = setup('activity', detail)
  assert.equal((template.match(/@click="handleCopy\(row\)"/g) || []).length, 2)
  await page.handleCopy({ activityId: 5 })
  assert.equal(page.title, '复制活动')
  assert.equal(page.form.activityName, '原活动 - 副本')
  assert.equal(page.form.status, '0')
  assert.equal(page.form.signCount, 0)
  page.cancel()
  assert.deepEqual(requests, [['GET', 5]])
  await page.handleCopy({ activityId: 5 })
  Object.assign(page.form, { activityId: 5, status: '1' })
  page.commitForm()
  page.commitForm()
  await new Promise(resolve => setImmediate(resolve))
  assert.deepEqual(requests.map(([method]) => method), ['GET', 'GET', 'POST'])
  assert.ok(!('activityId' in requests[2][1]))
  assert.equal(requests[2][1].vipPrice, 30)
  assert.equal(requests[2][1].status, '1')
  assert.equal(detail.signCount, 7)
  page.$destroy()
})

test('a member-card copy needs both permissions, clears the identifier and submits only a new card', async () => {
  const detail = { cardId: 7, cardKey: 'vip1', cardName: '会员卡', cardImage: '/profile/vip.jpg', status: '1', price: 50 }
  const blocked = setup('card', detail, ['add'])
  await blocked.page.handleCopy({ cardId: 7 })
  assert.equal(blocked.page.canCopy, false)
  assert.deepEqual(blocked.requests, [])
  blocked.page.$destroy()

  const { page, requests } = setup('card', detail)
  await page.handleCopy({ cardId: 7 })
  assert.equal(page.title, '复制会员卡')
  assert.equal(page.form.cardKey, '')
  assert.equal(page.form.status, '0')
  assert.ok(page.rules.cardKey.some(rule => rule.required))
  Object.assign(page.form, { cardId: 7, cardKey: 'vip-test', status: '1' })
  page.submitForm()
  await new Promise(resolve => setImmediate(resolve))
  assert.deepEqual(requests.map(([method]) => method), ['GET', 'POST'])
  assert.ok(!('cardId' in requests[1][1]))
  assert.equal(requests[1][1].cardKey, 'vip-test')
  assert.equal(requests[1][1].cardImage, detail.cardImage)
  assert.equal(detail.cardKey, 'vip1')
  page.$destroy()
})

test('all copy add functions send POST to the existing resource endpoint', async () => {
  for (const kind of ['goods', 'activity', 'card']) {
    const requests = []
    const file = new URL(`../src/api/system/app_${kind}.js`, import.meta.url)
    const api = readFileSync(file, 'utf8').replace(/^import .*$/gm, '').replace(/^export /gm, '')
    const add = vm.runInNewContext(`${api}\naddApp_${kind}`, { request: req => requests.push(req) })
    const payload = { status: '1' }
    await submitListingCopy(kind, payload, add)
    assert.equal(requests.length, 1)
    assert.equal(requests[0].method, 'post')
    assert.equal(requests[0].url, `/system/app_${kind}`)
    assert.equal(requests[0].data.status, '1')
  }
})
