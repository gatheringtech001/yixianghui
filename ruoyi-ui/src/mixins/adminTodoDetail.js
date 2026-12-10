import { todoDetailId } from '@/utils/admin-todos.mjs'

export default function adminTodoDetail(kind) {
  return {
    watch: { $route: 'maybeOpenTodo' },
    created() {
      this.$root.$on('admin-todo:open', this.reopenTodo)
      this.maybeOpenTodo()
    },
    beforeDestroy() { this.$root.$off('admin-todo:open', this.reopenTodo) },
    methods: {
      reopenTodo(eventKind) { if (kind === eventKind) this.maybeOpenTodo() },
      maybeOpenTodo() {
        const id = todoDetailId(this.$route, kind)
        if (id) Promise.resolve(this.openTodoDetail(id)).catch(() => {})
      },
      recordTodoSeen(id) {
        this.$store.dispatch('adminTodos/seen', { kind, id: String(id) })
      }
    }
  }
}
