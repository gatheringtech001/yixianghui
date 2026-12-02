import request from '@/utils/request'

export default {
  namespaced: true,
  state: () => ({ snapshot: null, summary: null, scope: 'all', page: 1, revision: 0, loading: false, error: false, markingAll: false }),
  mutations: {
    setMarkingAll(state, value) { state.markingAll = value },
    start(state, { scope, page }) {
      if (scope !== state.scope || page !== state.page) state.snapshot = null
      state.scope = scope
      state.page = page
      state.revision++
      state.loading = true
      state.error = false
    },
    finish(state, { revision, data }) {
      if (revision !== state.revision) return
      state.loading = false
      state.error = !data
      if (data) {
        state.page = data.page
        state.snapshot = data
        state.summary = { unreadTotal: data.unreadTotal, approvalPending: data.approvalPending, totals: data.totals, scopes: data.scopes }
      }
    }
  },
  actions: {
    async refresh({ state, commit }, { scope = state.scope, page = state.page } = {}) {
      commit('start', { scope, page })
      const revision = state.revision
      try {
        const { data } = await request({ url: '/system/admin-todos', method: 'get', params: { scope, page }, silentError: true })
        commit('finish', { revision, data })
      } catch (_) {
        commit('finish', { revision })
      }
    },
    async markAllSeen({ state, commit, dispatch }) {
      if (state.markingAll || !state.summary || !state.summary.unreadTotal) return
      commit('setMarkingAll', true)
      try {
        await request({ url: '/system/admin-todos/seen/all', method: 'put', headers: { repeatSubmit: false } })
        await dispatch('refresh', { page: 1 })
      } catch (_) {
        // The standard request interceptor reports write failures.
      } finally {
        commit('setMarkingAll', false)
      }
    },
    async seen({ dispatch }, { kind, id }) {
      try {
        await request({ url: '/system/admin-todos/seen/' + kind + '/' + id, method: 'put', headers: { repeatSubmit: false }, silentError: true })
        await dispatch('refresh')
      } catch (_) {
        // Keep the reminder unread if saving fails. Opening its detail again can retry.
      }
    }
  }
}
