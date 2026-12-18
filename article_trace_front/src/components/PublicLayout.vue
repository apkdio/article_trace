<script setup>
import PublicHeader from '@/components/PublicHeader.vue'

const search = defineModel('search', {default: ''})
const searchType = defineModel('searchType', {type: Number, default: 0})

defineProps({
    logoEnabled: {type: Boolean, default: true},
    showReset: {type: Boolean, default: false},
    placeholder: {type: String, default: '搜索感兴趣的内容...'},
    siteName: {type: String, default: '文迹'},
    footerPadding: {type: String, default: ''},
})
const emit = defineEmits(['search', 'reset'])
</script>

<template>
    <div class="public-layout-content">
        <PublicHeader v-model:search="search" v-model:search-type="searchType"
                      :logo-enabled="logoEnabled" :show-reset="showReset" :placeholder="placeholder"
                      @search="emit('search')" @reset="emit('reset')"/>
        <el-container class="outer-container">
            <slot/>
            <el-footer class="custom-footer"
                        :style="footerPadding ? {'--at-footer-padding': footerPadding} : undefined">
                © {{ new Date().getFullYear() }} {{ siteName }} · MIT License
            </el-footer>
        </el-container>
    </div>
</template>

<style lang="scss" scoped>
.outer-container {
    margin: 0 auto;
    padding: 0 20px;
    max-width: 1450px;
}

.custom-footer {
    /* Element 默认 60px 固定高度；页脚内容只有一行，改为随内容自适应 */
    --el-footer-height: auto;
    height: auto;
    text-align: center;
    color: var(--at-text-secondary);
    font-size: 13px;
    padding: var(--at-footer-padding, 10px 0 5px);
}

@media (max-width: 768px) {
    .custom-footer {
        font-size: 12px;
        padding: 20px 0 10px;
    }
}
</style>
