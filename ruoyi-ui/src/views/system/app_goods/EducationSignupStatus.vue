<template>
  <span v-if="!signup">—</span>
  <el-tag v-else-if="!editable" size="mini" type="info">{{ signup.label }}</el-tag>
  <el-dropdown v-else trigger="click" @command="$emit('change', $event === 'close')">
    <el-button size="mini" :disabled="disabled" :aria-label="'修改报名状态：' + signup.label">
      {{ signup.label }}<i class="el-icon-arrow-down el-icon--right" />
    </el-button>
    <el-dropdown-menu slot="dropdown">
      <el-dropdown-item :command="signup.nextEnded ? 'close' : 'reopen'">
        {{ signup.nextEnded ? '改为已结束' : '恢复报名' }}
      </el-dropdown-item>
    </el-dropdown-menu>
  </el-dropdown>
</template>

<script>
import { checkPermi } from '@/utils/permission'
import { educationSignupStatus } from '@/utils/listing-operations.mjs'

export default {
  props: {
    row: { type: Object, required: true },
    disabled: Boolean
  },
  computed: {
    signup() {
      return educationSignupStatus(this.row)
    },
    editable() {
      return this.signup && this.signup.nextEnded !== null && checkPermi(['system:app_goods:edit'])
    }
  }
}
</script>
