// Match shop-mnp/pages/classify/classify.vue, not the legacy goods_type dictionary.
const services = [
  { scope: 'hotel', label: '全国旅居', names: ['全国旅居'] },
  { scope: 'activity', label: '聚会活动', names: ['聚会活动'], activity: true },
  { scope: 'education', label: '芳华学院', names: ['老年教育'] },
  { scope: 'retail', label: '云南好物', names: ['云南好物', '云野好物'] }
]

export function orderServices(categories = []) {
  return services.map(service => {
    const root = categories.find(node => Number(node.parentId) === 0 && String(node.status) === '1' && service.names.includes(String(node.categoryName || '').trim()))
    return { ...service, categoryId: root?.categoryId ?? null }
  })
}

export function orderEducationSubjects(categories, entries = orderServices(categories)) {
  const rootId = entries.find(entry => entry.scope === 'education')?.categoryId
  if (rootId == null) return []
  return categories.filter(node => String(node.parentId) === String(rootId) && String(node.status) === '1')
}

export function goodsOrderQuery(query, scope = 'all', entries = []) {
  const entry = entries.find(item => item.scope === scope && !item.activity)
  // Missing mappings fail closed; clearing a subcategory means this business, never all orders.
  const selectedCategory = query.categoryId === '' ? null : query.categoryId
  const categoryId = scope === 'activity' ? null : scope === 'all' ? selectedCategory : (entry?.categoryId == null ? -1 : (selectedCategory ?? entry.categoryId))
  const { createdRange, ...filters } = query
  if (typeof filters.goodsName === 'string') filters.goodsName = filters.goodsName.trim() || null
  const [createdFrom, createdThrough] = Array.isArray(createdRange) ? createdRange : []
  if ((scope === 'all' || scope === 'activity') && createdFrom && createdThrough) {
    filters.params = { ...filters.params, createdFrom, createdThrough }
  }
  if (scope === 'activity') filters.activityOnly = true
  return { ...filters, businessType: null, goodsType: null, categoryId }
}

export function orderBusinessLabel(row, categories = [], entries = orderServices(categories)) {
  if (row.orderSource === 'activity') return '聚会活动'
  let node = categories.find(item => String(item.categoryId) === String(row.categoryId))
  const seen = new Set()
  while (node && Number(node.parentId) !== 0 && !seen.has(String(node.categoryId))) {
    seen.add(String(node.categoryId))
    node = categories.find(item => String(item.categoryId) === String(node.parentId))
  }
  const entry = node && entries.find(item => !item.activity && String(item.categoryId) === String(node.categoryId))
  return entry?.label || (row.categoryId == null ? '未分类' : '其他商品')
}

// Clear hidden fields too: changing tabs must not leave the previous business's filters active.
export function resetGoodsOrderQuery(query) {
  return Object.fromEntries(Object.keys(query).map(key => [key,
    key === 'pageSize' ? query.pageSize : key === 'pageNum' ? 1 : null]))
}

const text = value => String(value ?? '').trim()
const fullPhone = value => /[*＊]/.test(text(value)) ? '' : text(value)
const phoneKey = value => value.replace(/[\s()-]/g, '').replace(/^(?:\+86|0086)(?=1[3-9]\d{9}$)/, '')

// The saved nickname is not a verified legal name or the live WeChat profile.
export function orderContactLine(order) {
  const nickname = text(order.miniProgramNickname)
  const name = text(order.contactName) || text(order.addressInfo?.linkPerson)
  const contactPhone = fullPhone(order.contactPhone) || fullPhone(order.addressInfo?.linkMobile)
  const buyerPhone = fullPhone(order.buyerPhone)
  const details = []
  if (nickname) details.push({ label: '小程序昵称', value: nickname })
  if (name && name !== nickname) details.push({ label: '订单联系人', value: name })
  if (buyerPhone && contactPhone && phoneKey(buyerPhone) !== phoneKey(contactPhone)) {
    details.push({ label: '账号手机号', value: buyerPhone }, { label: '联系电话', value: contactPhone })
  } else if (contactPhone || buyerPhone) {
    details.push({ label: '手机号', value: contactPhone || buyerPhone })
  }
  return details
}
