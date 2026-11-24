import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import loadPage from '../../e2e/miniprogram/vue-page-harness.cjs'

const source = readFileSync(new URL('../utils/courseSignup.js', import.meta.url), 'utf8')
const { getCourseSignupPhase, getCourseApplyButtonText } = await import(
  'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
)
const lastMinute = new Date('2026-11-24T15:59:59Z')
const nextDay = new Date('2026-11-24T16:00:00Z')

test('only a signup deadline automatically ends a course, after the full China-local day', () => {
  assert.equal(getCourseSignupPhase({ signupEnd: '2026-11-24' }, lastMinute), 'open')
  assert.equal(getCourseSignupPhase({ signupEnd: '2026-11-24' }, nextDay), 'closed')
  assert.equal(getCourseSignupPhase({ startDate: '2026-11-01' }, nextDay), 'open')
})

test('admin ends and reopens an undated course; a dated course uses its dates', () => {
  assert.equal(getCourseSignupPhase({ signupClosed: true }, lastMinute), 'closed')
  assert.equal(getCourseSignupPhase({ signupClosed: false }, lastMinute), 'open')
  assert.equal(getCourseSignupPhase({ signupClosed: true, signupEnd: '2026-11-30' }, lastMinute), 'open')
  assert.equal(getCourseSignupPhase({ signupStart: '2026-12-01' }, lastMinute), 'not_start')
  assert.equal(getCourseApplyButtonText('closed'), '已结束')
})

test('course category keeps ended courses visible only in the ended group', async () => {
  const dates = [
    { goodsId: 1, signupEnd: '2000-01-01' },
    { goodsId: 2, signupClosed: true },
    { goodsId: 3, startDate: '2000-01-01' },
    { goodsId: 4, goodsType: 'online' }
  ]
  const calls = []
  const { page } = loadPage('pages/classify/classify.vue', {
    TabBar: {}, AuthProfilePopup: {}, sharePageMixin: {},
    getCourseSignupPhase, isVisibleCatalogGoods: item => item.status === '1',
    getGoodsCatrgorys: async () => ({ data: [] }),
    getGoodsList: async params => {
      calls.push(params)
      return { data: dates.map(({ goodsId, goodsType = 'education', ...educationExt }) => (
        { goodsId, goodsType, status: '1', educationExt }
      )) }
    }
  })
  Object.assign(page, {
    navbarList: [{ categoryId: 4, categoryName: '老年教育' }],
    navbarSelect: 4, setBodyScrollHeight() {},
    buildGoodsListItem: item => item
  })
  await page.getGoodsCatrgoryFn(4)
  assert.ok(page.goodsCatrgoryList.some(item => item.categoryName === '已结束'))
  await page.getGoodsListFn()
  assert.equal(Array.from(page.goodsList, x => x.goodsId).join(','), '3,4')
  page.goodsCatrgorySelect = 'ended'
  await page.getGoodsListFn()
  assert.equal(calls.at(-1).categoryId, 4)
  assert.equal(Array.from(page.goodsList, x => x.goodsId).join(','), '1,2')
})

test('ended course detail keeps its share route but does not start login or signup', () => {
  const { page } = loadPage('packagesMall/GoodsDetails/EducationGoodsDetails.vue', {
    AuthProfilePopup: {}, sharePageMixin: {},
    getCourseSignupPhase, getCourseApplyButtonText,
    getCourseSignupPhaseText: getCourseApplyButtonText,
    runWithAuth: () => assert.fail('disabled signup started authentication'),
    uni: { showToast() {} }
  })
  page.courseData = { id: 98, signupClosed: true }
  page.refreshSignupPhase()
  assert.equal(page.canApply, false)
  assert.equal(page.applyButtonText, '已结束')
  assert.equal(page.getShareConfig().query.id, 98)
  page.applyCourse()
})


test('returning to an ended detail offline retains the course and its share URL', async () => {
  const { page, component } = loadPage('packagesMall/GoodsDetails/EducationGoodsDetails.vue', {
    AuthProfilePopup: {}, sharePageMixin: {}, bindPageAuthPopup() {},
    getCourseSignupPhase, getGoodsInfo: async () => { throw new Error('offline') },
    uni: { getStorageSync: () => null }
  })
  Object.assign(page, {
    courseId: '98', courseData: { id: 98, name: '课程', signupClosed: true },
    setPageScrollHeight() {}
  })
  await component.onShow.call(page)
  assert.equal(page.courseData.name, '课程')
  assert.equal(page.getShareConfig().query.id, 98)
  assert.equal(page.canApply, false)
  assert.equal(page.loadError, '')
})

test('resumed confirmation reads administrator end and reopen before enabling submission', async () => {
  let signupClosed = true
  const { page, component } = loadPage('packagesMall/ConfirmOrder/EducationConfirmOrder.vue', {
    getCourseSignupPhase, parseCourseMeta: () => ({}),
    getGoodsInfo: async () => ({data: { goodsId: 98, goodsType: 'education', educationExt: { signupClosed } }})
  })
  Object.assign(page, { goodsId: '98', goodsDetail: { goodsId: 98 }, $nextTick() {} })
  const pending = component.onShow.call(page)
  assert.match(page.signupPeriodError, /核对/)
  await pending
  assert.equal(page.signupPeriodError, '课程已结束')
  signupClosed = false
  await component.onShow.call(page)
  assert.equal(page.signupPeriodError, '')
})
