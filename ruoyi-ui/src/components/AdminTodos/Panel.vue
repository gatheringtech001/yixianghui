<template>
  <section class="todo-panel" :aria-busy="loading ? 'true' : 'false'">
    <div class="todo-toolbar">
      <div class="todo-filters" aria-label="待办分类">
        <button v-for="tab in tabs" :key="tab.key" type="button" :aria-pressed="scope === tab.key" @click="select(tab.key)">
          {{ tab.label }} <span v-if="totals">{{ totals[tab.key] }}</span>
        </button>
      </div>
      <el-button type="text" class="todo-read-all" :loading="markingAll" :disabled="loading || error || !summary || !summary.unreadTotal" @click="markAllSeen">全部已读</el-button>
    </div>
    <p v-if="error" class="todo-status" role="status">待办刷新失败 <el-button type="text" @click="refresh()">重试</el-button></p>
    <p v-else-if="!snapshot" class="todo-status" role="status">正在读取待办…</p>
    <p v-else-if="!snapshot.items.length" class="todo-status">{{ scope === 'approval' ? '暂无待审批事项' : '暂无需要查看的事项' }}</p>
    <ul v-if="snapshot && snapshot.items.length" class="todo-list">
      <li v-for="item in snapshot.items" :key="item.kind + ':' + item.id">
        <button type="button" class="todo-row" @click="open(item)">
          <i class="todo-icon" :class="icons[item.kind]" aria-hidden="true" />
          <span class="todo-info">
            <strong>{{ item.title }}</strong>
            <small>{{ item.time || '时间未记录' }}<template v-if="item.amount != null"> · ¥{{ money(item.amount) }}</template></small>
          </span>
          <span v-if="item.pending" class="todo-tag pending">待审批</span>
          <span v-if="item.unread" class="todo-tag unread">未读</span>
          <i class="el-icon-arrow-right todo-arrow" aria-hidden="true" />
        </button>
      </li>
    </ul>
    <div v-if="snapshot && snapshot.total > snapshot.pageSize" class="todo-pages">
      <el-button size="mini" :disabled="loading || snapshot.page <= 1" @click="refresh({ page: snapshot.page - 1 })">上一页</el-button>
      <span>{{ snapshot.page }} / {{ Math.ceil(snapshot.total / snapshot.pageSize) }}</span>
      <el-button size="mini" :disabled="loading || snapshot.page * snapshot.pageSize >= snapshot.total" @click="refresh({ page: snapshot.page + 1 })">下一页</el-button>
    </div>
    <receipt-dialog ref="receipt" @loaded="receiptSeen" />
  </section>
</template>

<script>
import { mapActions, mapState } from 'vuex'
import { todoLocation, todoPaymentId } from '@/utils/admin-todos.mjs'
import ReceiptDialog from './ReceiptDialog'

const options = [
  { key: 'all', label: '全部' },
  { key: 'payment', label: '新收款' },
  { key: 'afterSale', label: '未读售后' },
  { key: 'approval', label: '待审批' }
]
const icons = { payment: 'el-icon-wallet', afterSale: 'el-icon-refresh-left', consultant: 'el-icon-document-checked' }

export default {
  name: 'AdminTodoPanel',
  components: { ReceiptDialog },
  data() { return { icons } },
  computed: {
    ...mapState('adminTodos', ['snapshot', 'summary', 'scope', 'loading', 'error', 'markingAll']),
    totals() { return this.summary && this.summary.totals },
    tabs() {
      const tabs = this.summary && this.summary.scopes
      return options.filter(tab => tab.key === 'all' || !tabs || tabs.includes(tab.key))
    }
  },
  methods: {
    ...mapActions('adminTodos', ['refresh', 'seen', 'markAllSeen']),
    receiptSeen(id) { this.seen({ kind: 'payment', id }) },
    money(amount) { return Number(amount).toFixed(2) },
    select(scope) { if (scope !== this.scope) this.refresh({ scope, page: 1 }) },
    open(item) {
      const paymentId = todoPaymentId(item)
      if (paymentId) {
        this.$refs.receipt.show(paymentId)
        return
      }
      const location = todoLocation(item)
      if (!location) return
      this.$emit('open-item')
      if (this.$route.fullPath === this.$router.resolve(location).route.fullPath) {
        this.$root.$emit('admin-todo:open', item.kind)
      } else {
        this.$router.push(location).catch(() => {})
      }
    }
  }
}
</script>

<style scoped>
.todo-panel { min-width: 0; color: #23344b; }
.todo-toolbar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 4px 10px; margin-bottom: 10px; }
.todo-filters { display: flex; flex-wrap: wrap; gap: 6px; }
.todo-read-all { white-space: nowrap; padding: 6px 0; }
.todo-filters button { padding: 6px 9px; border: 1px solid #e4e9f1; border-radius: 6px; background: #fff; color: #41536a; font-size: 13px; cursor: pointer; }
.todo-filters button[aria-pressed="true"] { border-color: #b6d5f8; background: #edf5ff; color: #175a9f; font-weight: 600; }
.todo-filters span { margin-left: 2px; font-variant-numeric: tabular-nums; }
.todo-status { color: #63748a; margin: 0; padding: 16px 2px 6px; }
.todo-list { list-style: none; padding: 0; margin: 0; }
.todo-list li { border-top: 1px solid #eef1f6; }
.todo-row { display: flex; width: 100%; gap: 8px; align-items: center; padding: 10px 0; border: 0; background: transparent; text-align: left; cursor: pointer; }
.todo-row:hover { background: #f7faff; }
.todo-icon { flex: 0 0 28px; text-align: center; line-height: 28px; border-radius: 6px; background: #eef4fc; color: #376b9c; }
.todo-info { display: grid; flex: 1; min-width: 0; gap: 4px; color: #25364e; overflow-wrap: anywhere; }
.todo-info strong { font-size: 14px; font-weight: 600; }
.todo-info small { color: #62748b; font-size: 12px; }
.todo-tag { flex: none; font-size: 11px; padding: 2px 4px; border-radius: 4px; }
.todo-tag.pending { color: #885909; background: #fff4dc; }
.todo-tag.unread { color: #9c2837; background: #fdecef; }
.todo-arrow { color: #60738b; }
.todo-pages { display: flex; justify-content: flex-end; align-items: center; gap: 10px; padding-top: 12px; color: #63748a; font-size: 13px; }
</style>
