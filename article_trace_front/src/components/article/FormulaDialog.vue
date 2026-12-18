<script setup>
import {computed, ref, watch} from 'vue'
import {ElMessage} from 'element-plus'
import {renderTex} from '@/utils/mathRender.js'

const visible = defineModel('visible', {type: Boolean, default: false})
const emit = defineEmits(['insert'])

const tex = ref('')
const display = ref(true)
const preview = computed(() => {
    const value = tex.value.trim()
    return value ? renderTex(value, display.value) : ''
})

watch(visible, (open) => {
    if (open) tex.value = ''
})

const insert = () => {
    const value = tex.value.trim()
    if (!value) {
        ElMessage.warning('请先写一条公式')
        return
    }
    // 块级 $$..$$、行内 \(..\)：展示端只认这两种，不认单独的 $..$（会吞掉「价格 $5 到 $10」）
    emit('insert', display.value ? `$$${value}$$` : `\\(${value}\\)`)
    visible.value = false
}
</script>

<template>
    <el-dialog v-model="visible" title="插入公式" width="520px" append-to-body>
        <el-input v-model="tex" type="textarea" :rows="3"
                  placeholder="只写 LaTeX 本体，例如 \frac{1}{2} 或 \sum_{i=1}^{n} i"/>
        <div class="formula-preview">
            <span class="formula-preview-label">预览</span>
            <div v-if="preview" class="formula-preview-body" v-html="preview"></div>
            <span v-else class="formula-empty">输入 LaTeX 后这里实时显示</span>
        </div>
        <el-radio-group v-model="display" size="small">
            <el-radio-button :value="false">行内</el-radio-button>
            <el-radio-button :value="true">独立一行</el-radio-button>
        </el-radio-group>
        <template #footer>
            <el-button @click="visible = false">取消</el-button>
            <el-button type="primary" @click="insert">插入</el-button>
        </template>
    </el-dialog>
</template>

<style lang="scss" scoped>
.formula-preview {
    margin: 12px 0;
    padding: 12px;
    border: 1px solid var(--at-border-warm);
    border-radius: 4px;
    background: var(--at-bg-stat);
    min-height: 56px;

    .formula-preview-label {
        display: block;
        margin-bottom: 6px;
        font-size: 12px;
        color: var(--at-text-secondary);
    }

    .formula-preview-body {
        overflow-x: auto;
        text-align: center;
    }

    .formula-empty {
        font-size: 13px;
        color: var(--at-text-secondary);
    }
}
</style>
