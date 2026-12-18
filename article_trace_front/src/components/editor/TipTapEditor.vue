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
import {normalizeIncomingHtml} from '@/components/editor/legacyHtml.js'
import ImageCropper from '@/components/ImageCropper.vue'
import {ElMessage, ElMessageBox} from 'element-plus'
import {Brush, Link, Picture, RefreshLeft, RefreshRight} from '@element-plus/icons-vue'
import {
  BODY_IMAGE_MAX_BASE64,
  BODY_IMAGE_MAX_BASE64_TEXT,
  BODY_IMAGE_MAX_EDGE,
  base64Length,
  bodyImageLimitError,
  bodyImageSourceError,
  compressBodyImage,
  isGifImageFile,
  measureBodyImages
} from '@/utils/bodyImages.js'

/**
 * TipTap 编辑器（迁移 spike）：内容进得去、改得动、出得来。
 * 正文排版与展示端共用 article-content.scss（.tiptap 根节点），保证所见即所得。
 * 对外契约与用法见 defineExpose：插入纯文本 / HTML、取 HTML、聚焦。
 */
const props = defineProps({
  modelValue: {type: String, default: ''}
})
const emit = defineEmits(['update:modelValue', 'blur', 'formula'])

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
const highlightColor = ref('')

/**
 * 工具栏控件要跟着光标/选区走：否则下拉框一直停在上次选的值，
 * 换一段文字再点同一个字号时「值没变」，change 不触发，等于点了没反应。
 */
const syncToolbarState = () => {
  const instance = editor.value
  if (!instance) return
  const textStyle = instance.getAttributes('textStyle') || {}
  fontSize.value = textStyle.fontSize || ''
  textColor.value = textStyle.color || ''
  highlightColor.value = instance.getAttributes('highlight').color || ''
}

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
  content: normalizeIncomingHtml(props.modelValue),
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
  onUpdate: ({editor: instance}) => {
    syncToolbarState()
    emit('update:modelValue', instance.getHTML())
  },
  onSelectionUpdate: () => syncToolbarState(),
  onBlur: () => emit('blur')
})

// 外部换文章 / 恢复草稿时整篇替换；自己 emit 出去的值会原样回来，跳过避免打断光标
watch(() => props.modelValue, (value) => {
  const instance = editor.value
  if (!instance) return
  if ((value || '') === instance.getHTML()) return
  instance.commands.setContent(normalizeIncomingHtml(value), {emitUpdate: false})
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

const cropperRef = ref()
let imageTask = Promise.resolve()

const insertImages = (files) => {
  const list = Array.from(files || [])
  if (!list.length || !editor.value) return
  // 连续粘贴/拖入时按批次串行，避免两个图片队列同时抢裁剪对话框
  imageTask = imageTask.then(() => insertImageBatch(list)).catch(() => {})
}

const insertImageBatch = async (files) => {
  const images = files.filter(file => file && file.type && file.type.startsWith('image/'))
  if (!images.length) return
  const valid = []
  for (const file of images) {
    const error = bodyImageSourceError(file)
    if (error) {
      ElMessage.error(error)
      continue
    }
    valid.push(file)
  }
  if (!valid.length) return

  const cropTotal = valid.filter(file => !isGifImageFile(file)).length
  let cropIndex = 0
  let skipAllCrop = false
  let stats = measureBodyImages(editor.value.getHTML())
  for (const file of valid) {
    if (!editor.value) return
    const countError = bodyImageLimitError(stats, 1, 0)
    if (countError) {
      ElMessage.warning(`${countError}，请删减后再插入`)
      break
    }
    let targetFile = file
    if (!isGifImageFile(file) && !skipAllCrop) {
      cropIndex += 1
      const canSkipAll = cropTotal - cropIndex > 0
      const result = await cropperRef.value.openFree(file, {
        title: cropTotal > 1 ? `裁剪正文图片（${cropIndex}/${cropTotal}）` : '裁剪正文图片',
        canSkipAll,
        maxEdge: BODY_IMAGE_MAX_EDGE
      })
      if (!result || result.action === 'cancel' || result.action === 'error') continue
      if (result.action === 'skipAll') {
        skipAllCrop = true
      } else if (result.action === 'confirm' && result.file) {
        targetFile = result.file
      }
    }
    try {
      const {dataUrl} = await compressBodyImage(targetFile)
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
      if (!editor.value) return
      // 插入图片后 TipTap 会选中该图片节点；连续插入前先把选区移到节点之后，否则下一张会覆盖上一张
      if (editor.value.state.selection.node) {
        editor.value.commands.setTextSelection(editor.value.state.selection.to)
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

/**
 * Tab 在浏览器里默认是「焦点跳到下一个控件」，编辑器里要改成缩进：
 * 列表内缩进/提升一级，其余位置插一个制表宽度的空格（用不换行空格，发布后 HTML 折叠空白也能看见）。
 */
const TAB_SPACES = '\u00a0\u00a0\u00a0\u00a0'
const onKeyDown = (event) => {
  if (event.key !== 'Tab' || event.ctrlKey || event.metaKey || event.altKey) return
  const instance = editor.value
  if (!instance || !instance.isFocused) return
  event.preventDefault()
  event.stopPropagation()
  if (instance.isActive('listItem')) {
    const command = event.shiftKey ? instance.chain().focus().liftListItem('listItem') : instance.chain().focus().sinkListItem('listItem')
    command.run()
    return
  }
  if (event.shiftKey) return
  // 代码块里用真空格，复制代码出去不会带一堆 &nbsp;
  const padding = instance.isActive('codeBlock') ? '    ' : TAB_SPACES
  instance.chain().focus().insertContent(padding).run()
}

onMounted(() => {
  const container = containerRef.value
  if (!container) return
  container.addEventListener('paste', onPaste, true)
  container.addEventListener('drop', onDrop, true)
  container.addEventListener('keydown', onKeyDown, true)
})
onBeforeUnmount(() => {
  const container = containerRef.value
  if (!container) return
  container.removeEventListener('paste', onPaste, true)
  container.removeEventListener('drop', onDrop, true)
  container.removeEventListener('keydown', onKeyDown, true)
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
    <div v-if="editor" class="tpt-toolbars">
      <div class="tpt-toolbar">
        <div class="tpt-group">
          <button type="button" class="tpt-btn" :disabled="!editor.can().undo()" title="撤销"
                  @click="editor.chain().focus().undo().run()">
            <el-icon><RefreshLeft/></el-icon>
          </button>
          <button type="button" class="tpt-btn" :disabled="!editor.can().redo()" title="重做"
                  @click="editor.chain().focus().redo().run()">
            <el-icon><RefreshRight/></el-icon>
          </button>
        </div>

        <div class="tpt-group">
          <button type="button" class="tpt-btn tpt-btn-text" :class="{active: isActive('heading', {level: 1})}"
                  title="一级标题" @click="editor.chain().focus().toggleHeading({level: 1}).run()">H1
          </button>
          <button type="button" class="tpt-btn tpt-btn-text" :class="{active: isActive('heading', {level: 2})}"
                  title="二级标题" @click="editor.chain().focus().toggleHeading({level: 2}).run()">H2
          </button>
          <button type="button" class="tpt-btn tpt-btn-text" :class="{active: isActive('heading', {level: 3})}"
                  title="三级标题" @click="editor.chain().focus().toggleHeading({level: 3}).run()">H3
          </button>
          <el-select v-model="fontSize" size="small" class="tpt-size" placeholder="字号"
                     :validate-event="false" @change="setFontSize">
            <el-option label="默认" value=""/>
            <el-option v-for="size in SIZE_OPTIONS" :key="size" :label="size" :value="size"/>
          </el-select>
        </div>

        <div class="tpt-group">
          <button type="button" class="tpt-btn tpt-glyph" :class="{active: isActive('bold')}" title="加粗"
                  @click="editor.chain().focus().toggleBold().run()"><b>B</b></button>
          <button type="button" class="tpt-btn tpt-glyph" :class="{active: isActive('italic')}" title="斜体"
                  @click="editor.chain().focus().toggleItalic().run()"><i>I</i></button>
          <button type="button" class="tpt-btn tpt-glyph" :class="{active: isActive('underline')}" title="下划线"
                  @click="editor.chain().focus().toggleUnderline().run()"><u>U</u></button>
          <button type="button" class="tpt-btn tpt-glyph" :class="{active: isActive('strike')}" title="删除线"
                  @click="editor.chain().focus().toggleStrike().run()"><s>S</s></button>
          <!-- 取色器自带的触发器只有色块和「×」，看不出改的是字色还是底色：自绘图标做视觉，透明的真实触发器接管点击 -->
          <span class="tpt-color" title="文字颜色">
            <span class="tpt-color-icon"><b>A</b><i :style="{background: textColor || 'var(--at-text-regular)'}"></i></span>
            <el-color-picker v-model="textColor" size="small" class="tpt-color-picker" @change="setColor"/>
          </span>
          <span class="tpt-color" title="背景色">
            <span class="tpt-color-icon">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M14.5 4.5l5 5L11 18H6v-5z"/>
                <path class="tpt-color-bar" d="M4.5 21.5h15" :style="{stroke: highlightColor}"/>
              </svg>
            </span>
            <el-color-picker v-model="highlightColor" size="small" class="tpt-color-picker" @change="setHighlight"/>
          </span>
        </div>

        <div class="tpt-group">
          <button type="button" class="tpt-btn" :class="{active: isActive('bulletList')}" title="无序列表"
                  @click="editor.chain().focus().toggleBulletList().run()">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <circle cx="5" cy="6.5" r="1.1" fill="currentColor" stroke="none"/>
              <circle cx="5" cy="12" r="1.1" fill="currentColor" stroke="none"/>
              <circle cx="5" cy="17.5" r="1.1" fill="currentColor" stroke="none"/>
              <path d="M9.5 6.5h10M9.5 12h10M9.5 17.5h10"/>
            </svg>
          </button>
          <button type="button" class="tpt-btn" :class="{active: isActive('orderedList')}" title="有序列表"
                  @click="editor.chain().focus().toggleOrderedList().run()">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <text x="2.4" y="9.2" font-size="7.5" font-weight="600" fill="currentColor" stroke="none">1</text>
              <text x="2.4" y="14.7" font-size="7.5" font-weight="600" fill="currentColor" stroke="none">2</text>
              <text x="2.4" y="20.2" font-size="7.5" font-weight="600" fill="currentColor" stroke="none">3</text>
              <path d="M10 6.5h10M10 12h10M10 17.5h10"/>
            </svg>
          </button>
          <button type="button" class="tpt-btn" :class="{active: isActive('blockquote')}" title="引用"
                  @click="editor.chain().focus().toggleBlockquote().run()">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M6 5v14"/>
              <path d="M11 8h9M11 12h9M11 16h5.5"/>
            </svg>
          </button>
          <button type="button" class="tpt-btn" :class="{active: isActive('codeBlock')}" title="代码块"
                  @click="editor.chain().focus().toggleCodeBlock().run()">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M8.5 7.5 4 12l4.5 4.5"/>
              <path d="M15.5 7.5 20 12l-4.5 4.5"/>
            </svg>
          </button>
          <button type="button" class="tpt-btn" title="减少缩进" @click="changeIndent(-1)">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M4 6h16M10 10h10M10 14h10M4 18h16"/>
              <path d="M7.5 10 4.5 12l3 2"/>
            </svg>
          </button>
          <button type="button" class="tpt-btn" title="增加缩进" @click="changeIndent(1)">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M4 6h16M10 10h10M10 14h10M4 18h16"/>
              <path d="M4.5 10l3 2-3 2"/>
            </svg>
          </button>
          <button type="button" class="tpt-btn" :class="{active: isActive('link')}" title="链接" @click="editLink">
            <el-icon><Link/></el-icon>
          </button>
        </div>

        <div class="tpt-group">
          <button type="button" class="tpt-btn" :class="{active: isActive({textAlign: 'left'})}" title="左对齐"
                  @click="editor.chain().focus().setTextAlign('left').run()">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M4 6h16M4 10h10M4 14h16M4 18h10"/>
            </svg>
          </button>
          <button type="button" class="tpt-btn" :class="{active: isActive({textAlign: 'center'})}" title="居中"
                  @click="editor.chain().focus().setTextAlign('center').run()">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M4 6h16M7 10h10M4 14h16M7 18h10"/>
            </svg>
          </button>
          <button type="button" class="tpt-btn" :class="{active: isActive({textAlign: 'right'})}" title="右对齐"
                  @click="editor.chain().focus().setTextAlign('right').run()">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M4 6h16M10 10h10M4 14h16M10 18h10"/>
            </svg>
          </button>
        </div>

        <div class="tpt-group">
          <el-popover placement="bottom" :width="240" trigger="click">
            <template #reference>
              <button type="button" class="tpt-btn" title="插入表格">
                <svg viewBox="0 0 24 24" aria-hidden="true">
                  <rect x="4" y="5" width="16" height="14" rx="1.5"/>
                  <path d="M4 10h16M4 14.5h16M10 5v14"/>
                </svg>
              </button>
            </template>
            <div class="tpt-table-pop">
              <el-input-number v-model="tableRows" :min="1" :max="20" size="small" controls-position="right"/>
              <span class="x">行 ×</span>
              <el-input-number v-model="tableCols" :min="1" :max="10" size="small" controls-position="right"/>
              <span class="x">列</span>
              <el-button size="small" type="primary" @click="insertTable">插入</el-button>
            </div>
          </el-popover>
          <button type="button" class="tpt-btn" title="插入图片" @click="pickImage">
            <el-icon><Picture/></el-icon>
          </button>
          <button type="button" class="tpt-btn tpt-glyph tpt-glyph-italic" title="插入公式" @click="emit('formula')">
            fx
          </button>
          <button type="button" class="tpt-btn" title="清除格式"
                  @click="editor.chain().focus().unsetAllMarks().clearNodes().run()">
            <el-icon><Brush/></el-icon>
          </button>
        </div>
      </div>

      <!-- 表格操作只在光标落进表格时出现，单独一行，不把主工具栏挤到换行 -->
      <div v-if="editor.isActive('table')" class="tpt-toolbar tpt-toolbar-table">
        <span class="tpt-table-label">表格</span>
        <button type="button" class="tpt-btn tpt-btn-text" @click="editor.chain().focus().addRowBefore().run()">
          上方加行
        </button>
        <button type="button" class="tpt-btn tpt-btn-text" @click="editor.chain().focus().addRowAfter().run()">
          下方加行
        </button>
        <button type="button" class="tpt-btn tpt-btn-text" @click="editor.chain().focus().deleteRow().run()">删行
        </button>
        <button type="button" class="tpt-btn tpt-btn-text" @click="editor.chain().focus().addColumnBefore().run()">
          左侧加列
        </button>
        <button type="button" class="tpt-btn tpt-btn-text" @click="editor.chain().focus().addColumnAfter().run()">
          右侧加列
        </button>
        <button type="button" class="tpt-btn tpt-btn-text" @click="editor.chain().focus().deleteColumn().run()">删列
        </button>
        <button type="button" class="tpt-btn tpt-btn-text" @click="editor.chain().focus().deleteTable().run()">删表
        </button>
      </div>
    </div>
    <EditorContent :editor="editor" class="tpt-content"/>
    <ImageCropper ref="cropperRef"/>
  </div>
</template>

<style scoped>
/* 外框与底色都由 ArticleManage 的 .editor-container 提供：这里若自带底色，方角会盖掉外框圆角处弯进来的那段边框 */
.tiptap-editor {
  width: 100%;
}

/* 两行工具栏共用一个吸顶容器：表格操作行出现时紧贴主工具栏一起吸顶，长文里编辑表格也够得着 */
.tpt-toolbars {
  position: sticky;
  top: calc(-1 * var(--el-drawer-padding-primary, 20px));
  z-index: 10;
  border-bottom: 1px solid var(--at-border-warm, #e5e0d4);
  /* 外框圆角 4px 减 1px 边框 = 3px，与边框内缘同心，角上不留缝 */
  border-radius: 3px 3px 0 0;
  background: var(--at-bg-stat, #f5f3ee);
}

.tpt-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 2px;
  padding: 6px 8px;
}

.tpt-toolbar-table {
  border-top: 1px solid var(--at-divider-warm, #ece7dc);
  background: var(--at-bg-card, #fdfcf9);
}

.tpt-group {
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 0 6px;
  border-left: 1px solid var(--at-border-warm, #e5e0d4);

  &:first-child {
    padding-left: 0;
    border-left: none;
  }
}

.tpt-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 28px;
  min-width: 28px;
  padding: 0 6px;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: var(--at-text-regular, #57534c);
  font-size: 13px;
  line-height: 1;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;

  &:hover {
    background: var(--at-bg-tint, #f0ece3);
    color: var(--at-text-main, #2c2a26);
  }

  &.active {
    background: var(--at-celadon-tag-bg, #e3f1ef);
    color: var(--at-celadon, #2b7a78);
  }

  &:disabled {
    opacity: 0.35;
    cursor: not-allowed;
    background: transparent;
  }

  .el-icon {
    font-size: 16px;
  }

  /* 只作用于自绘图标；Element Plus 图标包在 .el-icon 里，走的是 fill */
  > svg {
    width: 16px;
    height: 16px;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.7;
    stroke-linecap: round;
    stroke-linejoin: round;
  }
}

.tpt-btn-text {
  padding: 0 8px;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.5px;
}

.tpt-glyph {
  font-family: Georgia, "Times New Roman", serif;
  font-size: 14px;
}

.tpt-glyph-italic {
  font-style: italic;
  font-weight: 600;
}

.tpt-size {
  width: 88px;
}

/* 字号下拉融进工具栏：去掉自带的白底与描边。表单校验报错时整项会被染红，这里一并压掉 */
.tpt-toolbars .tpt-size :deep(.el-select__wrapper) {
  min-height: 28px;
  padding: 0 8px;
  border-radius: 6px;
  background-color: transparent;
  box-shadow: none;
  font-size: 13px;

  &:hover {
    background-color: var(--at-bg-tint, #f0ece3);
  }

  &.is-focused {
    background-color: var(--at-bg-card, #fdfcf9);
    box-shadow: 0 0 0 1px var(--at-celadon, #2b7a78) inset;
  }
}

/* 取色器：自绘图标做视觉，真实触发器透明铺满接管点击 */
.tpt-color {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: 6px;
  color: var(--at-text-regular, #57534c);
  transition: background-color 0.15s ease, color 0.15s ease;

  &:hover {
    background: var(--at-bg-tint, #f0ece3);
    color: var(--at-text-main, #2c2a26);
  }
}

.tpt-color-icon {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  line-height: 1;
  pointer-events: none;

  b {
    font-family: Georgia, "Times New Roman", serif;
    font-size: 13px;
    font-weight: 700;
  }

  i {
    display: block;
    width: 14px;
    height: 3px;
    margin-top: 1px;
    border-radius: 1px;
  }

  svg {
    width: 16px;
    height: 16px;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.7;
    stroke-linecap: round;
    stroke-linejoin: round;
  }

  .tpt-color-bar {
    stroke-width: 3;
  }
}

/* 取色器的根节点不带父组件 scope 属性，规则要经包裹层 :deep 才能命中 */
.tpt-color :deep(.tpt-color-picker) {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  opacity: 0;
}

.tpt-color :deep(.tpt-color-picker .el-color-picker__trigger) {
  width: 100%;
  height: 100%;
  padding: 0;
}

.tpt-table-label {
  margin: 0 4px 0 2px;
  font-size: 12px;
  font-weight: 600;
  color: var(--at-text-secondary, #8a847a);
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
  padding: 16px 20px;
}

/* 字号行高对齐阅读页（articleInfo 的 .article-detail-content），正文排版由 article-content.scss 统一给 */
.tpt-content :deep(.tiptap) {
  min-height: 350px;
  outline: none;
  font-size: 17px;
  line-height: 1.9;
  color: var(--at-text-main, #2c2a26);

  > :first-child {
    margin-top: 0;
  }

  p {
    margin: 0 0 0.5em;
  }
}

.tpt-content :deep(.tiptap p.is-editor-empty:first-child::before) {
  content: attr(data-placeholder);
  float: left;
  height: 0;
  pointer-events: none;
  color: var(--at-text-secondary, #8a847a);
}

/* 编辑态没有灯箱：图片不该给「点击放大」的暗示，暗色下也不压暗 */
.tpt-content :deep(.tiptap img) {
  cursor: default;
  filter: none;

  &:hover {
    transform: none;
    filter: none;
  }
}

/* 选中节点（图片 / 整张表）给一圈竹青描边 */
.tpt-content :deep(.tiptap .ProseMirror-selectednode) {
  outline: 2px solid var(--at-celadon, #2b7a78);
  outline-offset: 2px;
  border-radius: 4px;
}

.tpt-content :deep(.tiptap .tableWrapper) {
  overflow-x: auto;
}

.tpt-content :deep(.tiptap td.selectedCell),
.tpt-content :deep(.tiptap th.selectedCell) {
  background: var(--at-celadon-tag-bg, #e3f1ef);
}
</style>
