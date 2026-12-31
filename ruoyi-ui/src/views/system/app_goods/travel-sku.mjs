export function travelSkuRows(skus) {
  const ids = new Set(skus.map(sku => String(sku.skuId)))
  const groups = new Map()
  skus.forEach(sku => {
    const parent = String(sku.parSkuId || '0')
    const group = parent === '0' || ids.has(parent) ? parent : null
    if (!groups.has(group)) groups.set(group, [])
    groups.get(group).push(sku)
  })
  const rows = []
  const seen = new Set()
  function append(sku, group, depth) {
    const id = String(sku.skuId)
    if (seen.has(id)) return
    seen.add(id)
    rows.push({ skuId: sku.skuId, sku, group, depth })
    ;(groups.get(id) || []).forEach(child => append(child, id, depth + 1))
  }
  ;(groups.get('0') || []).forEach(sku => append(sku, '0', 0))
  // Keep malformed legacy rows visible without treating them as draggable roots.
  skus.forEach(sku => append(sku, null, 0))
  return rows
}

export function canMoveTravelSku(rows, fromId, toId) {
  const from = rows.find(row => String(row.skuId) === String(fromId))
  const to = rows.find(row => String(row.skuId) === String(toId))
  return Boolean(from && to && from !== to && from.group !== null && from.group === to.group &&
    (from.group === '0' || (from.sku.skuType === '202' && to.sku.skuType === '202')))
}

export function reorderTravelSkus(skus, fromId, toId, after) {
  const rows = travelSkuRows(skus)
  if (!canMoveTravelSku(rows, fromId, toId)) return skus
  const reordered = rows.map(row => row.sku)
  const [moved] = reordered.splice(reordered.findIndex(sku => String(sku.skuId) === String(fromId)), 1)
  reordered.splice(reordered.findIndex(sku => String(sku.skuId) === String(toId)) + (after ? 1 : 0), 0, moved)
  const ranked = travelSkuRows(reordered).map(({ sku }) => sku)
  return ranked.every((sku, index) => sku === rows[index].sku) ? skus : ranked
}

const isNonnegative = (value, integer = false) => {
  if (value == null) return true // Existing specifications can have unset values.
  const text = String(value).trim()
  return (integer ? /^\d+$/ : /^(?:\d+(?:\.\d*)?|\.\d+)$/).test(text) &&
    (integer ? Number(text) <= 2147483647 : Number.isFinite(Number(text)))
}

export function travelSkuValidation(skus, persisted = []) {
  const existing = new Map((persisted || []).map(sku => [String(sku.skuId), sku]))
  for (const [i, sku] of skus.entries()) {
    const original = existing.get(String(sku.skuId))
    const name = (sku.skuName || '').trim()
    if ((!original || original.skuName !== sku.skuName) && !name) return `第 ${i + 1} 行规格名称不能为空`
    if ((!original || original.price !== sku.price) && !isNonnegative(sku.price)) return `「${name}」售价须为非负数`
    if ((!original || original.stock !== sku.stock) && !isNonnegative(sku.stock, true)) return `「${name}」库存须为非负整数（最大 2147483647）`
  }
  return ''
}
