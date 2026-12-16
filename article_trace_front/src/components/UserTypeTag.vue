<script setup>
import {ROLE, ROLE_LABELS, ROLE_TAG_TYPES} from "@/constants/role.js"

defineProps({
    type: {type: Number, default: ROLE.READER}
})

const labelOf = (type) => ROLE_LABELS[type] || ROLE_LABELS[ROLE.READER]
const tagTypeOf = (type) => ROLE_TAG_TYPES[type] || ROLE_TAG_TYPES[ROLE.READER]
</script>

<template>
    <el-tag size="small" :type="tagTypeOf(type)" style="margin-left: 6px" disable-transitions>{{ labelOf(type) }}</el-tag>
</template>
