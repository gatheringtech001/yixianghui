export function isSingleSkuGoods(form) {
  return form.goodsType === 'education' || form.isSku !== 1
}

export function isPositivePrice(value) {
  if (typeof value !== 'number' && typeof value !== 'string') return false
  const text = String(value).trim()
  return /^(?:\d+(?:\.\d*)?|\.\d+)$/.test(text) && Number.isFinite(Number(text)) && Number(text) >= 0.01
}

export function defaultVipPrice(price, vipPrice) {
  return !isPositivePrice(vipPrice) && isPositivePrice(price) ? price : vipPrice
}

const isBlank = value => value == null || String(value).trim() === ''
const isWhole = (value, min) => !isBlank(value) && Number.isSafeInteger(Number(value)) && Number(value) >= min

export function goodsPricingError(form) {
  if (!isSingleSkuGoods(form)) return ''
  if (!isPositivePrice(form.price)) return '请填写大于 0 的价格（最低 0.01 元）'
  if (form.goodsType !== 'education') return ''

  const { classSizeMax, classSizeMin, lessonCount } = form.educationExt || {}
  if (!isWhole(classSizeMax, 1)) return '请填写班级上限，须为大于 0 的整数'
  if (!isBlank(classSizeMin) && !isWhole(classSizeMin, 0)) return '开班下限须为非负整数'
  if (Number(classSizeMin) > Number(classSizeMax)) return '班级上限不能小于开班下限'
  if (!isBlank(lessonCount) && !isWhole(lessonCount, 1)) return '课次须为大于 0 的整数'
  return ''
}
