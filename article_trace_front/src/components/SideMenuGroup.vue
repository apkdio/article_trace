<script setup>
defineProps({
    index: {type: String, required: true},
    title: {type: String, required: true},
    miniLabel: {type: String, default: ''},
    icon: {type: Object, required: true},
    items: {type: Array, default: () => []},
})
</script>

<template>
    <el-sub-menu :index="index">
        <template #title>
            <el-icon>
                <component :is="icon"/>
            </el-icon>
            <span>{{ title }}</span>
            <small v-if="miniLabel" class="menu-mini-label">{{ miniLabel }}</small>
        </template>
        <el-menu-item v-for="item in items" :key="item.index" :index="item.index">
            <el-icon>
                <component :is="item.icon"/>
            </el-icon>
            <span>{{ item.label }}</span>
        </el-menu-item>
    </el-sub-menu>
</template>
