import { plainContent } from './listing-operations.mjs'

const sectionNames = { course_content: '课程内容', signup_info: '报名信息', signup_notice: '报名须知' }
const schedule = /(?:上课时间|授课时间|课程时间)[：:\s]*[^\n；;。]*[0-9０-９]|周[一二三四五六日天][^\n；;。]{0,25}[0-9０-９]{1,2}\s*[：:]\s*[0-9０-９]{2}|每周\s*[0-9０-９一二两三四五六七八九十]+\s*次/
const venue = /(?:授课地点|上课地点|教学地点)[：:\s]*[^\n；;。]+|[\u4e00-\u9fa5]{1,14}(?:路|街|巷|弄)\s*[0-9０-９]+\s*号/
const capacity = /(?:班级上限|开班下限|班级人数)[：:\s]*[0-9０-９]+|(?:满|最多|不超过|限招|至少)\s*[0-9０-９]+\s*(?:名|人)|[0-9０-９]+\s*(?:名|人)(?:开班|上限)/
const lessons = /课次[：:\s]*[0-9０-９]+|共\s*[0-9０-９]+\s*(?:次课|节课|课次)/
const dates = /(?:开课(?:日期|时间)?[：:\s]*[0-9０-９]|[0-9０-９]{1,2}\s*月(?:份|\s*[0-9０-９]{1,2}\s*[日号])?\s*开课|报名(?:开始|截止)[：:\s]*[0-9０-９]|[0-9０-９]{1,2}\s*月\s*[0-9０-９]{1,2}\s*[日号](?:起开始|起|开始|截止)报名)/
const logistics = /线下报名|报名地点|现场报名|缴费|退费|退款|政策|签到/

function text(html) {
  return plainContent(String(html || '').replace(/&(?:#160|#xA0);/gi, ' ').replace(/&(?:lt|gt|quot|apos|#39);/gi, ' '))
    .replace(/[\u00a0\u200b\u3000]/g, ' ')
}
function compact(value) { return value.replace(/\s/g, '') }
function paragraphs(value) { return value.split('\n').map(compact).filter(line => line.length >= 16) }
function hasHeading(content, name) {
  return content.split('\n').some(line => line.trim().replace(/[：:]$/, '') === name)
}

export function educationCopyIssues(form, sections = []) {
  if (form.goodsType !== 'education') return []
  const main = text(form.content)
  const sources = [{ name: '简介', copy: text(form.description) }, { name: '商品正文', copy: main }]
  const issues = []
  const used = new Set()
  const labels = new Set()
  const mainParagraphs = new Set(paragraphs(main))
  for (const section of sections) {
    const name = sectionNames[section.id] || section.label
    const copy = text(section.content)
    if (!name || !copy) continue
    const key = section.id || name
    if (used.has(key) || labels.has(name)) issues.push({ source: name, field: '重复栏目' })
    used.add(key)
    labels.add(name)
    if (hasHeading(main, name) || (compact(copy).length >= 16 && compact(main).includes(compact(copy)))
        || paragraphs(copy).some(line => mainParagraphs.has(line))) {
      issues.push({ source: '商品正文', field: `与「${name}」重复` })
    }
    sources.push({ name, copy })
  }
  for (const { name, copy } of sources) {
    if (schedule.test(copy)) issues.push({ source: name, field: '上课时间' })
    const venueLines = copy.split(/[\n；;。]+/)
    if (venueLines.some(line => venue.test(line) && (/(?:授课|上课|教学)地点/.test(line) || !logistics.test(line)))) {
      issues.push({ source: name, field: '授课地点' })
    }
    if (capacity.test(copy)) issues.push({ source: name, field: '开班人数' })
    if (lessons.test(copy)) issues.push({ source: name, field: '课次' })
    if (dates.test(copy)) issues.push({ source: name, field: '开课或报名日期' })
  }
  return issues
}
