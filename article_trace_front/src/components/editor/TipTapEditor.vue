<script setup>
import {onBeforeUnmount, onMounted, ref, watch} from 'vue'
import {EditorContent, useEditor} from '@tiptap/vue-3'
import StarterKit from '@tiptap/starter-kit'
import Image from '@tiptap/extension-image'
import {TableKit} from '@tiptap/extension-table/kit'
import TextAlign from '@tiptap/extension-text-align'
import Placeholder from '@tiptap/extension-placeholder'
import {TextStyleKit} from '@tiptap/extension-text-style'
import Highlight from '@tiptap/extension-highlight'
import {Extension} from '@tiptap/core'
import {ElMessage, ElMessageBox} from 'element-plus'
import {
  BODY_IMAGE_MAX_BASE64,
  BODY_IMAGE_MAX_BASE64_TEXT,
  base64Length,
  bodyImageLimitError,
  compressBodyImage,
  measureBodyImages
} from '@/utils/bodyImages.js'

/**
 * TipTap 编辑器（迁移 spike）：只保证内容进得去、改得动、出得来，样式先毛坯。
 * 对外契约与用法见 defineExpose：插入纯文本 / HTML、取 HTML、聚焦。
 */
const props = defineProps({
  modelValue: {type: String, default: ''}
})
const emit = defineEmits(['update:modelValue', 'blur', 'formula', 'markdown'])

const SIZE_OPTIONS = ['14px', '16px', '18px', '20px', '24px', '28px']

/** 缩进：段落/标题额外挂一个 style padding-left，靠左/右缩进按钮改 */
const Indent = Extension.create({
  name: 'indent',
  addGlobalAttributes() {
    return [{
      types: ['paragraph', 'heading'],
      attributes: {
        indent: {
          default: 0,
          parseHTML: (el) => {
            const value = el.style.paddingLeft || ''
            const em = value.match(/^([\d.]+)em$/)
            if (em) return Math.round(parseFloat(em[1]) / 2)
            const px = value.match(/^([\d.]+)px$/)
            return px ? Math.round(parseFloat(px[1]) / 32) : 0
          },
          renderHTML: (attrs) => (attrs.indent ? {style: `padding-left: ${attrs.indent * 2}em`} : {})
        }
      }
    }]
  }
})

const fontSize = ref('')
const textColor = ref('')
const highlightColor = ref('#fff59d')

const setFontSize = (size) => {
  fontSize.value = size
  if (!editor.value) return
  if (!size) {
    editor.value.chain().focus().unsetFontSize().run()
    return
  }
  editor.value.chain().focus().setFontSize(size).run()
}

const setColor = (color) => {
  if (!editor.value) return
  if (!color) {
    editor.value.chain().focus().unsetColor().run()
    return
  }
  editor.value.chain().focus().setColor(color).run()
}

const setHighlight = (color) => {
  if (!editor.value) return
  if (!color) {
    editor.value.chain().focus().unsetHighlight().run()
    return
  }
  editor.value.chain().focus().toggleHighlight({color}).run()
}

const changeIndent = (delta) => {
  if (!editor.value) return
  const type = editor.value.isActive('heading') ? 'heading' : 'paragraph'
  const current = editor.value.getAttributes(type).indent || 0
  const next = Math.max(0, Math.min(8, current + delta))
  editor.value.chain().focus().updateAttributes(type, {indent: next}).run()
}

const containerRef = ref()
const editor = useEditor({
  content: props.modelValue || '',
  extensions: [
    StarterKit.configure({heading: {levels: [1, 2, 3, 4]}}),
    Image.configure({allowBase64: true}),
    TableKit.configure({table: {resizable: false}}),
    TextAlign.configure({types: ['heading', 'paragraph']}),
    Placeholder.configure({placeholder: '开始写正文……'}),
    TextStyleKit,
    Highlight.configure({multicolor: true}),
    Indent
  ],
  onUpdate: ({editor: instance}) => emit('update:modelValue', instance.getHTML()),
  onBlur: () => emit('blur')
})

// 外部换文章 / 恢复草稿时整篇替换；自己 emit 出去的值会原样回来，跳过避免打断光标
watch(() => props.modelValue, (value) => {
  const instance = editor.value
  if (!instance) return
  if ((value || '') === instance.getHTML()) return
  instance.commands.setContent(value || '', {emitUpdate: false})
})

const isActive = (name, attrs) => editor.value?.isActive(name, attrs) || false
const run = (chain) => chain.run()

const tableRows = ref(3)
const tableCols = ref(3)
const insertTable = () => run(editor.value.chain().focus().insertTable({
  rows: tableRows.value,
  cols: tableCols.value,
  withHeaderRow: true
}))

const imageFiles = (dataTransfer) => {
  const files = Array.from(dataTransfer?.files || []).filter(file => file.type && file.type.startsWith('image/'))
  if (files.length) return files
  return Array.from(dataTransfer?.items || [])
      .filter(item => item.kind === 'file' && item.type && item.type.startsWith('image/'))
      .map(item => item.getAsFile())
      .filter(Boolean)
}

const insertImages = async (files) => {
  const images = Array.from(files || []).filter(file => file && file.type && file.type.startsWith('image/'))
  if (!images.length || !editor.value) return
  let stats = measureBodyImages(editor.value.getHTML())
  for (const file of images) {
    const countError = bodyImageLimitError(stats, 1, 0)
    if (countError) {
      ElMessage.warning(`${countError}，请删减后再插入`)
      break
    }
    try {
      const {dataUrl} = await compressBodyImage(file)
      const size = base64Length(dataUrl)
      if (size > BODY_IMAGE_MAX_BASE64) {
        ElMessage.error(`单张图片不能超过 ${BODY_IMAGE_MAX_BASE64_TEXT}`)
        continue
      }
      const totalError = bodyImageLimitError(stats, 1, size)
      if (totalError) {
        ElMessage.warning(`${totalError}，请删减后再插入`)
        break
      }
      editor.value.chain().focus().insertContent({type: 'image', attrs: {src: dataUrl}}).run()
      stats = {count: stats.count + 1, totalBytes: stats.totalBytes + size}
    } catch (error) {
      ElMessage.error(error?.message || '图片处理失败')
    }
  }
}

const pickImage = () => {
  const input = document.createElement('input')
  input.type = 'file'
  input.accept = 'image/*'
  input.multiple = true
  input.addEventListener('change', () => insertImages(input.files))
  input.click()
}

const editLink = async () => {
  if (!editor.value) return
  const current = editor.value.getAttributes('link').href || ''
  try {
    const {value} = await ElMessageBox.prompt('输入链接地址（留空则移除链接）', '插入链接', {
      inputValue: current,
      confirmButtonText: '确定',
      cancelButtonText: '取消'
    })
    const href = (value || '').trim()
    if (!href) {
      editor.value.chain().focus().unsetLink().run()
      return
    }
    editor.value.chain().focus().extendMarkRange('link').setLink({href}).run()
  } catch {
    // 取消
  }
}

const onPaste = (event) => {
  const files = imageFiles(event.clipboardData)
  if (!files.length) return
  event.preventDefault()
  event.stopPropagation()
  insertImages(files)
}
const onDrop = (event) => {
  const files = imageFiles(event.dataTransfer)
  if (!files.length) return
  event.preventDefault()
  event.stopPropagation()
  insertImages(files)
}

onMounted(() => {
  const container = containerRef.value
  if (!container) return
  container.addEventListener('paste', onPaste, true)
  container.addEventListener('drop', onDrop, true)
})
onBeforeUnmount(() => {
  const container = containerRef.value
  if (!container) return
  container.removeEventListener('paste', onPaste, true)
  container.removeEventListener('drop', onDrop, true)
})

const insertText = (text) => {
  if (!text || !editor.value) return
  editor.value.chain().focus().insertContent(text).run()
}
const insertHTML = (html) => {
  if (!html || !editor.value) return
  editor.value.chain().focus().insertContent(html).run()
}

defineExpose({
  getHTML: () => editor.value?.getHTML() || '',
  insertText,
  insertHTML,
  focus: () => editor.value?.commands.focus()
})
</script>

<template>
  <div ref="containerRef" class="tiptap-editor">
    <div v-if="editor" class="tpt-toolbar">
      <button type="button" :disabled="!editor.can().undo()" title="撤销"
              @click="editor.chain().focus().undo().run()">↶
      </button>
      <button type="button" :disabled="!editor.can().redo()" title="重做"
              @click="editor.chain().focus().redo().run()">↷
      </button>
      <span class="sep"></span>
      <button type="button" :class="{active: isActive('heading', {level: 1})}"
              @click="editor.chain().focus().toggleHeading({level: 1}).run()">H1
      </button>
      <button type="button" :class="{active: isActive('heading', {level: 2})}"
              @click="editor.chain().focus().toggleHeading({level: 2}).run()">H2
      </button>
      <button type="button" :class="{active: isActive('heading', {level: 3})}"
              @click="editor.chain().focus().toggleHeading({level: 3}).run()">H3
      </button>
      <el-select v-model="fontSize" size="small" placeholder="字号" style="width: 88px"
                 @change="setFontSize">
        <el-option label="默认" value=""/>
        <el-option v-for="size in SIZE_OPTIONS" :key="size" :label="size" :value="size"/>
      </el-select>
      <span class="sep"></span>
      <button type="button" :class="{active: isActive('bold')}" @click="editor.chain().focus().toggleBold().run()">
        <b>B</b></button>
      <button type="button" :class="{active: isActive('italic')}" @click="editor.chain().focus().toggleItalic().run()">
        <i>I</i></button>
      <button type="button" :class="{active: isActive('underline')}"
              @click="editor.chain().focus().toggleUnderline().run()"><u>U</u></button>
      <button type="button" :class="{active: isActive('strike')}" @click="editor.chain().focus().toggleStrike().run()">
        <s>S</s></button>
      <el-color-picker v-model="textColor" size="small" title="文字颜色" @change="setColor"/>
      <el-color-picker v-model="highlightColor" size="small" title="背景色" @change="setHighlight"/>
      <span class="sep"></span>
      <button type="button" :class="{active: isActive('bulletList')}"
              @click="editor.chain().focus().toggleBulletList().run()">• 列表
      </button>
      <button type="button" :class="{active: isActive('orderedList')}"
              @click="editor.chain().focus().toggleOrderedList().run()">1. 列表
      </button>
      <button type="button" :class="{active: isActive('blockquote')}"
              @click="editor.chain().focus().toggleBlockquote().run()">引用
      </button>
      <button type="button" :class="{active: isActive('codeBlock')}"
              @click="editor.chain().focus().toggleCodeBlock().run()">代码块
      </button>
      <button type="button" @click="changeIndent(-1)">缩进-
      </button>
      <button type="button" @click="changeIndent(1)">缩进+
      </button>
      <button type="button" :class="{active: isActive('link')}" @click="editLink">链接</button>
      <span class="sep"></span>
      <button type="button" :class="{active: isActive({textAlign: 'left'})}"
              @click="editor.chain().focus().setTextAlign('left').run()">左
      </button>
      <button type="button" :class="{active: isActive({textAlign: 'center'})}"
              @click="editor.chain().focus().setTextAlign('center').run()">中
      </button>
      <button type="button" :class="{active: isActive({textAlign: 'right'})}"
              @click="editor.chain().focus().setTextAlign('right').run()">右
      </button>
      <span class="sep"></span>
      <el-popover placement="bottom" :width="240" trigger="click">
        <template #reference>
          <button type="button">表格</button>
        </template>
        <div class="tpt-table-pop">
          <el-input-number v-model="tableRows" :min="1" :max="20" size="small" controls-position="right"/>
          <span class="x">行 ×</span>
          <el-input-number v-model="tableCols" :min="1" :max="10" size="small" controls-position="right"/>
          <span class="x">列</span>
          <el-button size="small" type="primary" @click="insertTable">插入</el-button>
        </div>
      </el-popover>
      <button type="button" @click="pickImage">图片</button>
      <button type="button" @click="emit('formula')">公式</button>
      <button type="button" @click="emit('markdown')">MD 导入</button>
      <button type="button" @click="editor.chain().focus().unsetAllMarks().clearNodes().run()">清格式</button>
      <template v-if="editor.isActive('table')">
        <span class="sep"></span>
        <button type="button" @click="editor.chain().focus().addRowBefore().run()">上方加行</button>
        <button type="button" @click="editor.chain().focus().addRowAfter().run()">下方加行</button>
        <button type="button" @click="editor.chain().focus().deleteRow().run()">删行</button>
        <button type="button" @click="editor.chain().focus().addColumnBefore().run()">左侧加列</button>
        <button type="button" @click="editor.chain().focus().addColumnAfter().run()">右侧加列</button>
        <button type="button" @click="editor.chain().focus().deleteColumn().run()">删列</button>
        <button type="button" @click="editor.chain().focus().deleteTable().run()">删表</button>
      </template>
    </div>
    <EditorContent :editor="editor" class="tpt-content"/>
  </div>
</template>

<style scoped>
.tiptap-editor {
  width: 100%;
  border: 1px solid var(--at-border-warm, #e5e0d4);
  border-radius: 4px;
  background: var(--at-bg-card, #fff);
}

.tpt-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  padding: 6px;
  border-bottom: 1px solid var(--at-border-warm, #e5e0d4);
  position: sticky;
  top: calc(-1 * var(--el-drawer-padding-primary, 20px));
  z-index: 10;
  background: var(--at-bg-stat, #f5f3ee);
}

.tpt-toolbar button {
  border: 1px solid transparent;
  background: transparent;
  border-radius: 4px;
  padding: 2px 8px;
  cursor: pointer;
  font-size: 13px;
  color: var(--at-text-regular, #57534c);
}

.tpt-toolbar button:hover {
  background: var(--at-bg-tint, #efece4);
}

.tpt-toolbar button.active {
  background: var(--at-celadon-tag-bg, #e3f1ef);
}

.tpt-toolbar .sep {
  width: 1px;
  margin: 2px 4px;
  background: var(--at-border-warm, #e5e0d4);
}

.tpt-table-pop {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;

  .x {
    font-size: 12px;
    color: var(--at-text-regular, #57534c);
  }
}

.tpt-content {
  padding: 12px 16px;
  min-height: 350px;
}

.tpt-content :deep(.tiptap) {
  min-height: 350px;
  outline: none;
  font-size: 15px;
  line-height: 1.7;
}

.tpt-content :deep(.tiptap p.is-editor-empty:first-child::before) {
  content: attr(data-placeholder);
  float: left;
  height: 0;
  pointer-events: none;
  color: #b0aa9e;
}

.tpt-content :deep(.tiptap table) {
  border-collapse: collapse;
  width: 100%;
}

.tpt-content :deep(.tiptap table td),
.tpt-content :deep(.tiptap table th) {
  border: 1px solid #d9d4c8;
  padding: 4px 8px;
}
</style>
