<template>
  <dl v-if="contacts.length" class="order-contact-line" :class="{ compact }" aria-label="联系人信息">
    <div v-for="item in contacts" :key="item.label" class="order-contact-item">
      <dt>{{ item.label }}</dt>
      <dd :class="{ 'order-contact-phone': /号|电话/.test(item.label) }">{{ item.value }}</dd>
    </div>
  </dl>
  <p v-else class="order-contact-line order-contact-empty" :class="{ compact }">未记录联系人信息</p>
</template>

<script>
import { orderContactLine } from '@/utils/goods-order-filters.mjs'

export default {
  name: 'OrderContactDetails',
  props: {
    order: { type: Object, required: true },
    compact: Boolean
  },
  computed: {
    contacts() { return orderContactLine(this.order) }
  }
}
</script>

<style scoped>
.order-contact-line { display: flex; flex-wrap: wrap; align-items: baseline; gap: 8px 18px; margin: 0; padding: 10px 12px; background: #f5f7fa; border-radius: 6px; }
.order-contact-line.compact { gap: 2px 14px; padding: 0; margin-top: 4px; background: none; font-size: 13px; line-height: 1.5; }
.order-contact-item { display: flex; align-items: baseline; gap: 6px; max-width: 100%; min-width: 0; }
.order-contact-item dt { flex: 0 0 auto; color: #606266; }
.order-contact-item dd { min-width: 0; margin: 0; color: #303133; font-weight: 500; overflow-wrap: anywhere; }
.order-contact-phone { font-variant-numeric: tabular-nums; }
.order-contact-empty { color: #606266; }
</style>
