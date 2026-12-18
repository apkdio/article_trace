<script setup>
import {ROLE, ROLE_LABELS, ROLE_TAG_TYPES} from "@/constants/role.js"

defineProps({
    type: {type: Number, default: ROLE.READER},
    size: {type: String, default: 'small'},
    tagType: {type: String, default: ''},
    effect: {type: String, default: ''},
    round: {type: Boolean, default: false},
    plain: {type: Boolean, default: false},
    label: {type: String, default: ''},
})

const labelOf = (type) => ROLE_LABELS[type] || ROLE_LABELS[ROLE.READER]
const tagTypeOf = (type) => ROLE_TAG_TYPES[type] || ROLE_TAG_TYPES[ROLE.READER]
</script>

<template>
    <el-tag :size="size" :type="tagType || tagTypeOf(type)" :effect="effect || undefined"
            :round="round" :plain="plain" disable-transitions class="user-type-tag">
        {{ label || labelOf(type) }}
    </el-tag>
</template>
