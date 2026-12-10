<template>
  <el-dialog title="收款详情" :visible="visible" @update:visible="setVisible" width="min(520px, calc(100vw - 24px))" append-to-body>
    <el-descriptions v-if="detail" :column="1" border>
      <el-descriptions-item label="支付金额">{{ detail.payMoney == null ? '—' : '¥' + (Number(detail.payMoney) / 100).toFixed(2) }}</el-descriptions-item>
      <el-descriptions-item label="支付状态">{{ detail.status === '1' ? '支付成功' : '未支付成功' }}</el-descriptions-item>
      <el-descriptions-item label="支付说明">{{ detail.payDescription || detail.payName || '—' }}</el-descriptions-item>
      <el-descriptions-item label="支付单号"><span style="overflow-wrap:anywhere">{{ detail.payNo || '—' }}</span></el-descriptions-item>
      <el-descriptions-item label="业务订单">{{ detail.orderId || '—' }}</el-descriptions-item>
      <el-descriptions-item label="记录时间">{{ detail.updateTime || detail.createTime || '—' }}</el-descriptions-item>
    </el-descriptions>
    <p v-else-if="loading" role="status">正在读取收款详情…</p>
    <p v-else role="status">未能读取收款详情 <el-button type="text" @click="show(id)">重试</el-button></p>
  </el-dialog>
</template>

<script>
import { getApp_pay_log } from '@/api/system/app_pay_log'

export default {
  name: 'AdminReceiptDialog',
  data() { return { visible: false, loading: false, detail: null, id: null, revision: 0 } },
  methods: {
    setVisible(value) {
      this.visible = value
      if (!value) {
        this.revision++
        this.detail = null
      }
    },
    async show(id) {
      const current = ++this.revision
      this.id = id
      this.detail = null
      this.loading = true
      this.visible = true
      try {
        const { data } = await getApp_pay_log(id, { silentError: true })
        if (!data || current !== this.revision) return
        this.detail = data
        this.$emit('loaded', id)
      } catch (_) {
        // Keep the reminder unread and offer a retry in the dialog.
      } finally {
        if (current === this.revision) this.loading = false
      }
    }
  }
}
</script>
