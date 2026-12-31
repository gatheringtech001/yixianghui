<template>
  <div class="travel-sku">
    <dl class="travel-sku-help">
      <div><dt>标准</dt><dd>房型；自选晚数的房费按每晚售价 × 晚数 × 房间数计算。</dd></div>
      <div><dt>自选</dt><dd>可另选的供餐方案，按人数和晚数计价。</dd></div>
      <div><dt>组合</dt><dd>挂在房型下的固定套餐，按「属性」里的套餐价或每晚价计价，不使用本行售价。</dd></div>
      <div><dt>库存 / 库存单位</dt><dd>记录规格数量与计量单位（如间、份）。旅居下单不按此校验或扣减库存；启用状态及有效期仍影响预订。</dd></div>
    </dl>
    <p class="travel-sku-instructions">表内可直接编辑。拖动手柄调整同层顺序，横向滑动可查看全部字段，最后点击「预览并保存」。</p>
    <el-table ref="table" :data="rows" border row-key="skuId" style="width: 100%">
      <el-table-column label="排序" width="55" align="center">
        <template #default="{ row }">
          <button type="button" class="travel-sku-handle" :data-sku-id="row.skuId"
                  :disabled="!canDrag(row)" :aria-label="'排序：' + row.sku.skuName"
                  title="拖动或按 ↑ / ↓ 调整同层顺序"
                  @keydown.up.prevent="moveByKey(row, -1)" @keydown.down.prevent="moveByKey(row, 1)">
            <i class="el-icon-rank" aria-hidden="true"></i>
          </button>
        </template>
      </el-table-column>
      <el-table-column label="规格名称" min-width="130">
        <template #default="{ row }">
          <div class="travel-sku-name" :style="{ paddingLeft: (row.depth ? 16 : 0) + 'px' }">
            <el-input size="mini" :value="row.sku.skuName" maxlength="100" :label="'规格名称：' + row.sku.skuName"
                      @input="$set(row.sku, 'skuName', $event)" />
          </div>
        </template>
      </el-table-column>
      <el-table-column label="类型" width="62">
        <template #default="{ row }">
          <el-tag v-if="row.sku.skuType === '200'" size="small">标准</el-tag>
          <el-tag v-else-if="row.sku.skuType === '201'" size="small">自选</el-tag>
          <el-tag v-else-if="row.sku.skuType === '202'" size="small" type="success">组合</el-tag>
          <el-tag v-else size="small" type="info">其他</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="售价 (元)" width="82">
        <template #default="{ row }">
          <el-input size="mini" inputmode="decimal" :value="row.sku.price" :label="'售价 (元)：' + row.sku.skuName"
                    @input="$set(row.sku, 'price', $event)" />
        </template>
      </el-table-column>
      <el-table-column label="库存" width="71">
        <template #default="{ row }">
          <el-input size="mini" inputmode="numeric" :value="row.sku.stock" :label="'库存：' + row.sku.skuName"
                    @input="$set(row.sku, 'stock', $event)" />
        </template>
      </el-table-column>
      <el-table-column label="库存单位" width="80">
        <template #default="{ row }">
          <el-input size="mini" :value="row.sku.stockUnit" maxlength="20" :label="'库存单位：' + row.sku.skuName"
                    @input="$set(row.sku, 'stockUnit', $event)" />
        </template>
      </el-table-column>
      <el-table-column prop="sku.skuCode" label="编码" width="66" show-overflow-tooltip />
      <el-table-column label="状态" width="92">
        <template #default="{ row }">
          <div class="travel-sku-status">
            <el-switch v-model="row.sku.status" active-value="1" inactive-value="0" aria-label="启用规格" />
            <span>{{ row.sku.status === '1' ? '启用' : '停用' }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="168">
        <template #default="{ row }">
          <div class="travel-sku-actions">
            <el-button size="mini" @click="$emit('edit', row.sku)">编辑</el-button>
            <el-button size="mini" @click="$emit('options', row.sku)">属性</el-button>
            <el-button size="mini" type="danger" @click="$emit('remove', row.sku)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<script>
import Sortable from 'sortablejs'
import { canMoveTravelSku, travelSkuRows } from './travel-sku.mjs'

const rowId = el => el && el.querySelector('.travel-sku-handle')?.dataset.skuId

export default {
  props: { skus: { type: Array, required: true } },
  computed: {
    rows() { return travelSkuRows(this.skus) }
  },
  mounted() {
    this.$nextTick(() => {
      if (!this.$refs.table) return
      const body = this.$refs.table.$el.querySelector('.el-table__body-wrapper tbody')
      if (!body) return
      let next = null
      let target = null
      this._sortable = Sortable.create(body, {
        handle: '.travel-sku-handle:not(:disabled)',
        draggable: '.el-table__row',
        forceFallback: true,
        fallbackOnBody: true,
        fallbackTolerance: 4,
        onStart: ({ item }) => { next = item.nextElementSibling; target = null },
        onMove: ({ dragged, related, willInsertAfter }) => {
          const toId = rowId(related)
          if (!canMoveTravelSku(this.rows, rowId(dragged), toId)) return false
          target = { toId, after: willInsertAfter }
          return true
        },
        onEnd: ({ item, oldIndex, newIndex }) => {
          // Sortable moves DOM nodes; restore them before letting Vue apply the new draft order.
          body.insertBefore(item, next)
          if (target && oldIndex !== newIndex) this.$emit('move', rowId(item), target.toId, target.after)
        }
      })
    })
  },
  beforeDestroy() {
    if (this._sortable) this._sortable.destroy()
  },
  methods: {
    canDrag(row) {
      return this.rows.some(peer => canMoveTravelSku(this.rows, row.skuId, peer.skuId))
    },
    moveByKey(row, offset) {
      const siblings = this.rows.filter(peer => peer === row || canMoveTravelSku(this.rows, row.skuId, peer.skuId))
      const target = siblings[siblings.indexOf(row) + offset]
      if (target) this.$emit('move', row.skuId, target.skuId, offset > 0)
    }
  }
}
</script>

<style scoped>
.travel-sku-help { margin: 0 0 10px; padding: 10px 12px; background: #f5f7fa; border-radius: 4px; line-height: 1.55; }
.travel-sku-help div { display: flex; flex-wrap: wrap; column-gap: 8px; }
.travel-sku-help dt { font-weight: 600; white-space: nowrap; }
.travel-sku-help dd { margin: 0; color: #606266; flex: 1 1 160px; }
.travel-sku-instructions { margin: 0 0 10px; color: #606266; font-size: 13px; line-height: 1.5; }
.travel-sku-handle { width: 30px; height: 28px; border: 1px solid #dcdfe6; border-radius: 4px; background: #fff; color: #606266; cursor: grab; touch-action: none; }
.travel-sku-handle:disabled { opacity: .4; cursor: default; }
.travel-sku-handle:not(:disabled):focus-visible { outline: 2px solid #409eff; outline-offset: -2px; }
.travel-sku .el-tag { padding: 0 6px; white-space: nowrap; }
.travel-sku ::v-deep .el-input__inner { padding-left: 8px; padding-right: 8px; }
.travel-sku-status, .travel-sku-actions { display: flex; gap: 6px; align-items: center; white-space: nowrap; }
.travel-sku-actions .el-button { margin-left: 0; padding-left: 9px; padding-right: 9px; }
</style>
