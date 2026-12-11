import { defaultVipPrice, isSingleSkuGoods } from './goods-pricing.mjs'

// Copy only reusable fields from the listing DTOs, never the source's audit or identity fields.
// URL fields are references; copying a listing does not copy or delete files.
const fields = {
  goods: 'categoryId categoryIds deptId goodsName goodsCover goodsImages description tags price vipPrice unit specifications stock goodsType isTop isHot attrIds attrValues isSku awardType awardParentRatio awardGrandParentRatio awardGolden content expressFee weight',
  activity: 'categoryId categoryIds deptId activityName address activityCover description tags isTop isHot maxCount signEndTime activityTime activityEndTime isFree price vipPrice content',
  card: 'cardName cardImage description price expiration content discountType',
  sku: 'skuName skuType status sortOrder validTime invalidTime stock stockUnit price',
  option: 'optionName optionParam status optionType optionValue optionValueUnit optionSort skuSeqNo',
  feature: 'sectionId sectionName content sortOrder minContentLength',
  education: 'courseTime coursePlace teacherName lessonCount classSizeMax classSizeMin startDate signupStart signupEnd materialNote consultPhone'
}
const nameField = { goods: 'goodsName', activity: 'activityName', card: 'cardName' }
const suffix = ' - 副本'
const temporary = id => typeof id === 'string' && id.startsWith('temp_')

function pick(source, type, extra = '') {
  const result = {}
  for (const field of (fields[type] + extra).split(' ')) {
    const value = source[field]
    if (value !== undefined) result[field] = value !== null && typeof value === 'object'
      ? JSON.parse(JSON.stringify(value)) : value
  }
  return result
}

const isRoot = id => id == null || id === '' || String(id) === '0'

export function createListingCopy(kind, source) {
  const draft = pick(source, kind)
  const label = nameField[kind]
  const limit = kind === 'card' ? 100 : 255
  draft[label] = Array.from(draft[label] || '').slice(0, limit - suffix.length).join('') + suffix
  draft.status = '0'
  if (kind === 'goods') {
    if (isSingleSkuGoods(draft)) draft.vipPrice = defaultVipPrice(draft.price, draft.vipPrice)
    draft.saleCount = 0
    draft.viewCount = 0
    const skus = source.optionList || []
    const ids = new Map(skus.map((sku, i) => [String(sku.skuId), { sku, key: `temp_copy_sku_${i}` }]))
    draft.optionList = skus.map((sku, i) => {
      const parent = isRoot(sku.parSkuId) ? null : ids.get(String(sku.parSkuId))
      if (!isRoot(sku.parSkuId) && (!parent || !isRoot(parent.sku.parSkuId))) {
        throw new Error('原商品的规格父级无效，请先修正后再复制')
      }
      return {
        ...pick(sku, 'sku'),
        skuId: `temp_copy_sku_${i}`,
        parSkuId: parent ? parent.key : 0,
        saleNum: 0,
        options: (sku.options || []).map((option, j) => ({
          ...pick(option, 'option'), optionId: `temp_copy_option_${i}_${j}`
        }))
      }
    })
    draft.features = Array.isArray(source.features) ? source.features.map(row => pick(row, 'feature'))
      : JSON.parse(JSON.stringify(source.features || {}))
    draft.educationExt = source.educationExt ? pick(source.educationExt, 'education') : null
    // One seat may have come from the old input's implicit clamp. Confirm capacity
    // afresh for a new course; an ordinary edit still retains the actual saved value.
    if (draft.goodsType === 'education' && Number(draft.educationExt?.classSizeMax) === 1) {
      draft.educationExt.classSizeMax = null
    }
  } else if (kind === 'activity') {
    draft.signCount = 0
    draft.viewCount = 0
  } else {
    draft.cardKey = ''
  }
  return draft
}

// A copy can never select the update API. Sanitize again at the write boundary, keeping
// only the temporary SKU linkage protocol understood by POST (not original DB IDs).
export async function submitListingCopy(kind, draft, add) {
  const extras = {
    goods: ' status saleCount viewCount',
    activity: ' status signCount viewCount',
    card: ' status cardKey'
  }
  const payload = pick(draft, kind, extras[kind])
  if (kind === 'goods') {
    payload.optionList = (draft.optionList || []).map(sku => {
      const row = pick(sku, 'sku', ' saleNum skuCode')
      if (temporary(sku.tmpSkuId)) row.tmpSkuId = sku.tmpSkuId
      if (temporary(sku.tmpParSkuId)) row.tmpParSkuId = sku.tmpParSkuId
      else if (!isRoot(sku.parSkuId)) throw new Error('副本规格不能引用原商品规格')
      else row.parSkuId = 0
      row.options = (sku.options || []).map(option => pick(option, 'option'))
      return row
    })
    payload.features = (draft.features || []).map(row => pick(row, 'feature'))
    if (draft.educationExt) payload.educationExt = pick(draft.educationExt, 'education')
  }
  return add(payload)
}
