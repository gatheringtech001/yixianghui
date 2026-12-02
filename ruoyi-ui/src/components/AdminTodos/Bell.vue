<template>
  <span v-if="canSee" class="todo-entry">
    <button class="todo-bell" type="button" :aria-label="bellLabel" aria-haspopup="dialog" :aria-expanded="open ? 'true' : 'false'" @click="show">
      <i class="el-icon-bell" aria-hidden="true" />
      <span class="todo-label">待办</span>
      <span v-if="unread" class="todo-count" aria-hidden="true">{{ unread > 99 ? '99+' : unread }}</span>
      <span v-else-if="pending" class="todo-pending-dot" aria-hidden="true" />
    </button>
    <el-dialog title="待办提醒" :visible.sync="open" width="min(480px, calc(100vw - 24px))" custom-class="admin-todo-dialog" append-to-body :close-on-click-modal="false">
      <admin-todo-panel @open-item="open = false" />
    </el-dialog>
  </span>
</template>

<script>
import AdminTodoPanel from './Panel'
import { mapActions, mapState } from 'vuex'
import { canSeeAdminTodos } from '@/utils/admin-todos.mjs'

export default {
  name: 'AdminTodoBell',
  components: { AdminTodoPanel },
  data() { return { open: false, timer: null } },
  computed: {
    ...mapState('adminTodos', ['summary']),
    canSee() { return canSeeAdminTodos(this.$store.getters.permissions) },
    unread() { return this.summary ? this.summary.unreadTotal : 0 },
    pending() { return this.summary ? this.summary.approvalPending : 0 },
    bellLabel() { return '待办提醒' + (this.unread ? '，' + this.unread + ' 项未读' : '') + (this.pending ? '，' + this.pending + ' 项待审批' : '') }
  },
  watch: {
    canSee: { immediate: true, handler(allowed) { if (allowed) this.refresh() } }
  },
  mounted() {
    this.timer = window.setInterval(this.refreshIfVisible, 60000)
    document.addEventListener('visibilitychange', this.refreshIfVisible)
  },
  beforeDestroy() {
    window.clearInterval(this.timer)
    document.removeEventListener('visibilitychange', this.refreshIfVisible)
  },
  methods: {
    ...mapActions('adminTodos', ['refresh']),
    refreshIfVisible() { if (this.canSee && !document.hidden) this.refresh() },
    show() { this.open = true; this.refresh() }
  }
}
</script>

<style scoped>
.todo-entry { display: inline-flex; height: 50px; align-items: center; vertical-align: top; }
.todo-bell { display: inline-flex; align-items: center; gap: 4px; position: relative; min-height: 40px; padding: 0 8px; border: 0; border-radius: 6px; background: transparent; color: #33475e; cursor: pointer; font-size: 13px; }
.todo-bell:hover { background: #f0f5fb; }
.todo-bell i { font-size: 19px; }
.todo-count { min-width: 18px; padding: 1px 3px; border-radius: 12px; background: #c5374a; color: #fff; font-size: 11px; line-height: 15px; }
.todo-pending-dot { width: 7px; height: 7px; background: #b36a12; border-radius: 50%; }
@media (max-width: 440px) { .todo-label { display: none; } }
</style>
<style>
.admin-todo-dialog .el-dialog__body { padding-top: 4px; max-height: 68vh; overflow-y: auto; }
.admin-todo-dialog .el-dialog__header { padding-bottom: 14px; }
</style>
