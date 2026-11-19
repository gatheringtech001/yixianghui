import test from 'node:test'
import assert from 'node:assert/strict'
import { educationCopyIssues } from '../src/utils/education-copy.mjs'

const course = { goodsType: 'education' }
const sections = [
  { id: 'course_content', content: '<p>通过低负重训练改善平衡与身体姿态。</p>' },
  { id: 'signup_info', content: '<h3>报名方式</h3><p>线下报名：共江路660号。</p><p>现场咨询工作日9:00-17:00。</p>' },
  { id: 'signup_notice', content: '<p>请在缴费后妥善保留凭证。</p>' }
]

test('course facts are maintained in course fields, and enrollment logistics stay in the copy', () => {
  assert.deepEqual(educationCopyIssues({ ...course, description: '适合初学者。', content: '<p>教室设有电梯。</p>', educationExt: { courseTime: '周一9:15', coursePlace: '共江路700号', classSizeMin: 20 } }, sections), [])
})

test('duplicated headlines and denormalized facts identify their editing locations', () => {
  const issues = educationCopyIssues({ ...course,
    description: '周一/周四上午9: 15-10: 15，每周2次，3月份开课。共江路700号二楼。',
    content: '<h2>课程内容</h2><p>练习。</p><h2>报名信息</h2><p>授课地点：共江路666号；共10次课；满20人开班。</p>'
  }, sections)
  for (const [source, field] of [['简介','上课时间'], ['简介','授课地点'], ['简介','开课或报名日期'], ['商品正文','与「课程内容」重复'], ['商品正文','与「报名信息」重复'], ['商品正文','授课地点'], ['商品正文','开班人数'], ['商品正文','课次']]) {
    assert.ok(issues.some(issue => issue.source === source && issue.field === field), field)
  }
})

test('same section body without a heading still counts as duplication, but non-course goods are untouched', () => {
  const section = { id: 'course_content', content: '<p>通过低负重的肌肉训练学习力量、平衡与身体姿态练习。</p>' }
  assert.equal(educationCopyIssues({ ...course, content: section.content }, [section])[0].source, '商品正文')
  assert.deepEqual(educationCopyIssues({ goodsType: 'hotel', content: section.content }, [section]), [])
})

test('repeat checking does not change provided copy, and duplicate submitted sections are recognized', () => {
  const draft = { ...course, content: '上课时间：9:15' }
  const before = JSON.stringify(draft)
  assert.ok(educationCopyIssues(draft, [sections[0], sections[0]]).some(issue => issue.field === '重复栏目'))
  assert.equal(JSON.stringify(draft), before)
})

test('a pasted paragraph in a longer section is identified without guessing which version to keep', () => {
  const paragraph = '<p>通过低负重的肌肉训练学习力量、平衡与身体姿态练习。</p>'
  const issues = educationCopyIssues({ ...course, content: paragraph + '<p>补充介绍。</p>' }, [
    { id: 'course_content', content: '<p>课程亮点。</p>' + paragraph }
  ])
  assert.deepEqual(issues, [{ source: '商品正文', field: '与「课程内容」重复' }])
})
