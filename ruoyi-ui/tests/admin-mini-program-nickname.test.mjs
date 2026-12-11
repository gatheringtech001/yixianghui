import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

const views = new URL('../src/views/system/', import.meta.url)
const read = file => readFileSync(new URL(file, views), 'utf8')

test('customer has its own nickname column and detail field alongside customer name', () => {
  const columns = read('app_customer/customerColumns.js')
  const table = read('app_customer/CustomerBitableTable.vue')
  const detail = read('app_customer/index.vue')
  assert.match(columns, /'customerName',\s*'miniProgramNickname',/)
  assert.match(columns, /prop: 'miniProgramNickname', label: '小程序昵称'/)
  assert.match(table, /col\.prop === 'miniProgramNickname'.*scope\.row\.miniProgramNickname \|\| '未记录'/)
  assert.match(detail, /label="客户姓名"\s*>\{\{ form\.customerName/)
  assert.match(detail, /label="小程序昵称"\s*>\{\{ form\.miniProgramNickname \|\| '未记录'/)
})

for (const [view, contactField] of [
  ['app_goods_order', 'contactName'],
  ['app_activity_order', 'signName']
]) {
  test(view + ' shows a separate nickname field in the list and the detail form', () => {
    const source = read(view + '/index.vue')
    assert.match(source, /<el-table-column[^>]*label="小程序昵称"[^>]*>\s*<template[^>]*>\s*\{\{ scope\.row\.miniProgramNickname \|\| '未记录'/)
    assert.match(source, new RegExp(contactField))
    assert.match(source, /<el-form-item[^>]*label="小程序昵称"[^>]*>\s*\{\{ form\.miniProgramNickname \|\| '未记录'/)
  })
}

test('existing customer column preferences show the new column without dropping other choices', async () => {
  const values = new Map([
    ['app_customer_visible_columns', JSON.stringify(['customerName', 'returnVisit'])]
  ])
  const previous = Object.getOwnPropertyDescriptor(globalThis, 'localStorage')
  Object.defineProperty(globalThis, 'localStorage', {
    configurable: true,
    value: { getItem: key => values.get(key), setItem: (key, value) => values.set(key, value) }
  })
  try {
    const source = read('app_customer/customerColumns.js')
    const { loadVisibleColumnProps, saveVisibleColumnProps } = await import('data:text/javascript,' + encodeURIComponent(source))
    assert.deepEqual(loadVisibleColumnProps(), ['customerName', 'miniProgramNickname', 'returnVisit'])
    saveVisibleColumnProps(['customerName', 'returnVisit'])
    assert.deepEqual(loadVisibleColumnProps(), ['customerName', 'returnVisit'])
  } finally {
    if (previous) Object.defineProperty(globalThis, 'localStorage', previous)
    else delete globalThis.localStorage
  }
})
