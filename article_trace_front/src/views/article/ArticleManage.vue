<script setup>

import {
  Clock, Delete, Edit, Plus, Picture, Search, User, Calendar, Timer, UserFilled,
  DArrowLeft, DArrowRight
} from '@element-plus/icons-vue'
import cover from '@/assets/defaultCover.jpg'
import {nextTick, onBeforeUnmount, onMounted, computed, ref, watch} from 'vue'
import {clearDraft, loadDraft, saveDraft} from '@/utils/articleDraft.js'
import SessionExpiryChip from '@/components/SessionExpiryChip.vue'
import {addCategory, getAllCategories} from "@/api/category.js";
import {
  addArticleService, deleteArticleService,
  getArticleHistoryService, getArticleHistoryVersionService,
  getArticleVersionService, getArticleWithConditions, getArticleWithConditionsMaster,
  updateArticleService
} from "@/api/article.js";
import {Delta, Quill, QuillEditor} from '@vueup/vue-quill'
import '@vueup/vue-quill/dist/vue-quill.snow.css'
import {userInfoStore} from "@/stores/userInfo.js";
import {checkPersonInfo} from "@/api/checkPersonInfo.js";
import router from "@/router/index.js";
import {checkType} from "@/api/user.js";
import {CROP_PRESETS, checkImageFile, MAX_IMAGE_SIZE, MAX_SOURCE_IMAGE_SIZE} from "@/utils/upload.js";
import {
  BODY_IMAGE_MAX_BASE64,
  BODY_IMAGE_MAX_BASE64_TEXT,
  BODY_IMAGE_MAX_COUNT,
  BODY_IMAGE_TOTAL_MAX_BASE64,
  BODY_IMAGE_TOTAL_MAX_TEXT,
  base64Length,
  bodyImageLimitError,
  compressBodyImage,
  formatImageSize,
  measureBodyImages
} from "@/utils/bodyImages.js";
import {confirmCompleteProfile, promptMasterPassword} from "@/utils/confirm.js";
import {errorText} from "@/utils/errorText.js";
import {markdownToHtml, sanitizeImportedHtml, splitMarkdownTables} from "@/utils/markdown.js";
import {startVersionWatch} from "@/utils/versionWatch.js";
import {renderMathIn, renderTex} from "@/utils/mathRender.js";
import PageHeader from "@/components/PageHeader.vue";
import ImageCropper from "@/components/ImageCropper.vue";


const categories = ref([])
const articles = ref([])
const isLoading = ref(true)
const conditionRef = ref({})
const tableRef = ref()
const errorList = ref({})
const pageNum = ref(1)
const total = ref(0)
const pageSize = ref(5)
const quillEditorRef = ref()
const editorContainerRef = ref()
// 编辑器实例：ready 之前 getQuill() 会抛异常，而打开 / 关闭抽屉都要经过编辑器——统一从这里取，取不到就当没有
const quillReady = ref(false)
// Quill 的按钮只有图标、没有说明（`clean` 那个「T 带叉」尤其容易被当成乱码），补一层原生 title
const TOOLBAR_TITLES = {
  header: '标题层级',
  size: '字号',
  bold: '加粗',
  italic: '斜体',
  underline: '下划线',
  strike: '删除线',
  color: '文字颜色',
  background: '背景色',
  list: '列表',
  indent: '缩进',
  align: '对齐',
  blockquote: '引用',
  'code-block': '代码块',
  link: '链接',
  image: '图片',
  formula: '插入公式（LaTeX）',
  markdown: '导入 Markdown',
  clean: '清除格式（先选中要清理的文字）'
}
const applyToolbarTitles = () => {
  const toolbar = editorContainerRef.value?.querySelector('.ql-toolbar')
  if (!toolbar) return
  const titleOf = (el) => Object.keys(TOOLBAR_TITLES).find(key => el.classList.contains(`ql-${key}`))
  toolbar.querySelectorAll('button').forEach(btn => {
    const key = titleOf(btn)
    if (key) btn.title = TOOLBAR_TITLES[key]
  })
  toolbar.querySelectorAll('.ql-picker').forEach(picker => {
    const key = titleOf(picker)
    if (key) picker.title = TOOLBAR_TITLES[key]
  })
}
// 回填：正文里存的是 <div class="ql-table-embed"><table>…</table></div>，
// 不认回去就会像普通 div 一样被摊平成文字（Quill 1.3 的 matcher 支持选择器）
const applyTableMatcher = () => {
  const quill = currentQuill()
  if (!quill) return
  quill.clipboard.addMatcher('.ql-table-embed', (node, delta) => {
    const table = node.querySelector('table')
    return table ? new Delta().insert({tableEmbed: table.outerHTML}) : delta
  })
}

const onQuillReady = () => {
  quillReady.value = true
  applyTableMatcher()
  applyToolbarTitles()
  applyInlineCodeExit()
  applyBodyImageEntry()
  applyScrollingContainer()
}

/**
 * Quill 默认把 .ql-editor 当滚动容器，真正滚动的是抽屉内容区：
 * 粘贴后它 focus() 再「恢复 scrollTop」，恢复的是编辑器自己（恒为 0），
 * 浏览器却已把整块编辑器滚进视口——表现就是粘完跳回顶部。
 */
const applyScrollingContainer = () => {
  const quill = currentQuill()
  const scroller = editorContainerRef.value?.closest('.el-drawer__body')
  if (quill && scroller) quill.scrollingContainer = scroller
}

/**
 * 光标停在行内代码的右边缘时，按「代码外」继续输入。
 * Quill 的待输入格式取自左边字符，从 `` `abc` `` 里右移出来会重新继承 code，
 * 导致继续输入仍落在代码框里；这里在选区变化时主动把它清掉。
 * 只处理 code：加粗 / 斜体按 Quill 默认（右移后继续加粗）更符合预期。
 */
const applyInlineCodeExit = () => {
  const quill = currentQuill()
  if (!quill) return
  quill.on('selection-change', (range) => {
    if (!range || range.length !== 0 || range.index <= 0) return
    const before = quill.getFormat(range.index - 1)
    // 取右边那个字符的格式：getFormat(index) 在边界上会算成左叶子，永远带 code
    const after = quill.getFormat(range.index, 1) || {}
    if (before.code && !after.code) {
      quill.format('code', false)
    }
  })
}
const currentQuill = () => {
  if (!quillReady.value || !quillEditorRef.value) return null
  try {
    return quillEditorRef.value.getQuill()
  } catch {
    return null
  }
}

/**
 * 正文插图：工具栏 / 粘贴 / 拖拽共用这一个入口，压缩与限额只写一份。
 * 逐张串行处理——并发压缩多张大图容易把主线程卡住，也分不清哪张失败。
 */
const insertBodyImages = async (files, quill, startIndex) => {
  const images = Array.from(files || []).filter(file => file && file.type && file.type.startsWith('image/'))
  if (!images.length) return
  let stats = measureBodyImages(quill.root.innerHTML)
  let index = typeof startIndex === 'number'
      ? startIndex
      : (quill.getSelection(true)?.index ?? quill.getLength())
  for (const file of images) {
    const countError = bodyImageLimitError(stats, 1, 0)
    if (countError) {
      ElMessage.warning(`${countError}，请删减后再插入`)
      break
    }
    try {
      const {dataUrl} = await compressBodyImage(file)
      const size = base64Length(dataUrl)
      // 动图不压缩，compressBodyImage 里已拦过一次；这里兜住其余漏网的超限图
      if (size > BODY_IMAGE_MAX_BASE64) {
        ElMessage.error(`单张图片不能超过 ${BODY_IMAGE_MAX_BASE64_TEXT}`)
        continue
      }
      const totalError = bodyImageLimitError(stats, 1, size)
      if (totalError) {
        ElMessage.warning(`${totalError}，请删减后再插入`)
        break
      }
      quill.insertEmbed(index, 'image', dataUrl, 'user')
      index += 1
      stats = {count: stats.count + 1, totalBytes: stats.totalBytes + size}
    } catch (error) {
      ElMessage.error(error?.message || '图片处理失败')
    }
  }
  quill.setSelection(Math.min(index, Math.max(0, quill.getLength() - 1)), 0, 'silent')
}

const openBodyImagePicker = () => {
  const quill = currentQuill()
  if (!quill) return
  const input = document.createElement('input')
  input.type = 'file'
  input.accept = 'image/*'
  input.multiple = true
  input.addEventListener('change', () => insertBodyImages(input.files, quill))
  input.click()
}

/**
 * 粘贴 / 拖拽插图：在编辑器外层捕获，先于 Quill 的剪贴板模块拦下图片文件。
 * 挂在容器而不是 .ql-editor 上——同一元素上的监听按注册顺序执行，压不住 Quill 已注册的 paste。
 */
const applyBodyImageEntry = () => {
  const quill = currentQuill()
  const container = editorContainerRef.value
  if (!quill || !container || container.dataset.bodyImageBound === '1') return
  container.dataset.bodyImageBound = '1'
  // 截图/复制图片时有的浏览器只给 items 不给 files，两条都取
  const imageFiles = (dataTransfer) => {
    const files = Array.from(dataTransfer?.files || [])
        .filter(file => file.type && file.type.startsWith('image/'))
    if (files.length) return files
    return Array.from(dataTransfer?.items || [])
        .filter(item => item.kind === 'file' && item.type && item.type.startsWith('image/'))
        .map(item => item.getAsFile())
        .filter(Boolean)
  }
  const onPaste = (event) => {
    const files = imageFiles(event.clipboardData)
    if (!files.length) return
    event.preventDefault()
    event.stopPropagation()
    insertBodyImages(files, quill)
  }
  const onDrop = (event) => {
    const files = imageFiles(event.dataTransfer)
    if (!files.length) return
    event.preventDefault()
    event.stopPropagation()
    insertBodyImages(files, quill)
  }
  container.addEventListener('paste', onPaste, true)
  container.addEventListener('drop', onDrop, true)
}

const previewDrawer = ref(false)
const visibleDrawer = ref(false)
const drawerTitle = ref('')
const coverRef = ref(false)
const cropperRef = ref()
const articleModelRef = ref()
const articleModel = ref({
  id: '',
  title: '',
  categoryId: '',
  coverImgSrc: '',
  coverImg: '',
  content: '',
  state: ''
})
const previewData = ref({})

// 正文图片计数：与插入/保存共用同一份统计，避免「计数说没超、保存却被拦」
const bodyImageStats = computed(() => measureBodyImages(articleModel.value.content))
const bodyImageNearLimit = computed(() => {
  const {count, totalBytes} = bodyImageStats.value
  return count >= Math.ceil(BODY_IMAGE_MAX_COUNT * 0.8)
      || totalBytes >= BODY_IMAGE_TOTAL_MAX_BASE64 * 0.8
})

// 正文字数：去标签、去空白后的字符数（中英文都按字符算，emoji 按 1 个）
const wordCount = computed(() => {
  const html = articleModel.value.content || ''
  if (!html) return 0
  const text = html.replace(/<[^>]*>/g, ' ').replace(/&nbsp;/gi, ' ')
  return Array.from(text.replace(/\s+/g, '')).length
})

// 封面延后到提交时才上传：选好文件先本地预览，避免「还没决定发布就落存储」产生孤儿对象
const pendingCover = ref(null)
const coverPreviewUrl = ref('')

// 字号档位：class 驱动（后端白名单已放行 class），展示侧 CSS 在 assets/quill-content.scss
const SIZE_OPTIONS = ['14px', '16px', '18px', '20px', '24px', '28px']
const SizeAttributor = Quill.import('attributors/class/size')
SizeAttributor.whitelist = SIZE_OPTIONS
Quill.register(SizeAttributor, true)

// 表格以「只读块」存在正文里：Quill 1.3 没有表格格式，整张表逃不过被摊平，只能整块嵌进来。
// 类名要留着——回填时靠它把 <div class="ql-table-embed"> 认回嵌入块（见 applyTableMatcher）。
const BlockEmbed = Quill.import('blots/block/embed')
class TableEmbed extends BlockEmbed {
  static create(value) {
    const node = super.create(value)
    node.setAttribute('contenteditable', 'false')
    node.innerHTML = typeof value === 'string' ? value : ''
    return node
  }

  static value(node) {
    return node.innerHTML
  }
}

TableEmbed.blotName = 'tableEmbed'
TableEmbed.tagName = 'DIV'
TableEmbed.className = 'ql-table-embed'
Quill.register(TableEmbed)

const previewContentRef = ref()
const formulaDialog = ref(false)
const formulaTex = ref('')
const formulaDisplay = ref(true)
const formulaPreview = ref('')
const markdownDialog = ref(false)
const markdownText = ref('')
// 打开对话框时记下光标位置：对话框一开编辑器就失焦，插入时取不到 selection
let insertIndex = null

const openPreview = async (row) => {
  historyMode.value = false
  previewData.value = row
  previewDrawer.value = true
  await nextTick()
  renderMathIn(previewContentRef.value)
}

// 时光机：复用预览抽屉，左侧展示可折叠的 Git 风格纵向时间线（只读，不提供恢复）
const historyMode = ref(false)
const historyLoading = ref(false)
const historyItems = ref([])
const historyVersion = ref(null)
const historySidebarCollapsed = ref(false)
const currentHistoryVersion = computed(() => {
  const last = historyItems.value[historyItems.value.length - 1]
  return last ? last.contentVersion : null
})
// 倒序排列：最新版本在顶部，方便像 Git 记录一样自上而下回溯
const reversedHistoryItems = computed(() => [...historyItems.value].reverse())

// 抽屉关掉就退出历史模式，下次普通预览不残留下拉与恢复按钮
watch(previewDrawer, (visible) => {
  if (!visible) {
    historyMode.value = false
    historyItems.value = []
    historyVersion.value = null
    historySidebarCollapsed.value = false
  }
})

// 仅当标题实际溢出时才触发平滑滚动，避免短标题悬停晃动
const onHistoryNodeEnter = (e) => {
  const box = e.currentTarget?.querySelector('.history-node-title')
  const text = box?.querySelector('.history-node-title-text')
  if (!box || !text) return
  const overflow = text.scrollWidth - box.clientWidth
  if (overflow > 2) {
    const duration = Math.max(2.2, overflow / 36)
    box.classList.add('is-scrolling')
    text.style.setProperty('--scroll-dist', `${overflow}px`)
    text.style.setProperty('--scroll-duration', `${duration.toFixed(2)}s`)
  }
}

const onHistoryNodeLeave = (e) => {
  const box = e.currentTarget?.querySelector('.history-node-title')
  const text = box?.querySelector('.history-node-title-text')
  if (!box || !text) return
  box.classList.remove('is-scrolling')
  text.style.removeProperty('--scroll-dist')
  text.style.removeProperty('--scroll-duration')
}

const showHistoryVersion = async (version) => {
  const id = previewData.value.id
  if (!id || version == null) return
  historyVersion.value = version
  historyLoading.value = true
  try {
    const res = await getArticleHistoryVersionService(id, version)
    if (res.code !== 0) {
      ElMessage.error(errorText(res.message, '该版本读取失败！'))
      return
    }
    previewData.value = {...previewData.value, title: res.data.title || previewData.value.title,
      content: res.data.content || ''}
    await nextTick()
    renderMathIn(previewContentRef.value)
  } catch (e) {
    ElMessage.error('该版本读取失败！')
  } finally {
    historyLoading.value = false
  }
}

const openHistory = async (row) => {
  historyMode.value = true
  previewData.value = {...row}
  previewDrawer.value = true
  historyItems.value = []
  historyVersion.value = null
  historyLoading.value = true
  try {
    const res = await getArticleHistoryService(row.id)
    if (res.code !== 0) {
      ElMessage.error(errorText(res.message, '历史版本加载失败！'))
      return
    }
    historyItems.value = res.data || []
    if (!historyItems.value.length) {
      ElMessage.info('这篇文章还没有历史版本')
      return
    }
    await showHistoryVersion(currentHistoryVersion.value)
  } catch (e) {
    ElMessage.error('历史版本加载失败！')
  } finally {
    historyLoading.value = false
  }
}

const rememberCursor = () => {
  const quill = currentQuill()
  if (!quill) {
    insertIndex = null
    return
  }
  const range = quill.getSelection(true)
  insertIndex = range ? range.index : Math.max(0, quill.getLength() - 1)
}

const updateFormulaPreview = () => {
  const tex = formulaTex.value.trim()
  formulaPreview.value = tex ? renderTex(tex, formulaDisplay.value) : ''
}

watch([formulaTex, formulaDisplay], updateFormulaPreview)

const openFormulaDialog = () => {
  rememberCursor()
  formulaTex.value = ''
  formulaPreview.value = ''
  formulaDialog.value = true
}

const insertPlainText = (text) => {
  const quill = currentQuill()
  if (!quill) return
  const index = insertIndex === null ? Math.max(0, quill.getLength() - 1) : insertIndex
  quill.insertText(index, text, 'user')
  quill.setSelection(index + text.length, 0, 'silent')
}

const insertFormula = () => {
  const tex = formulaTex.value.trim()
  if (!tex) {
    ElMessage.warning('请先写一条公式')
    return
  }
  // 块级 $$..$$、行内 \(..\)：展示端只认这两种，不认单独的 $..$（它会吞掉「价格 $5 到 $10」）
  insertPlainText(formulaDisplay.value ? `$$${tex}$$` : `\\(${tex}\\)`)
  formulaDialog.value = false
}

const openMarkdownDialog = () => {
  rememberCursor()
  markdownDialog.value = true
}

/** 插入点是否已经在行首（前一字符是换行或位于文档开头） */
const atLineStart = (quill, index) => index <= 0 || quill.getText(index - 1, 1) === '\n'

/** 块级内容不能从行中间开始，否则 Quill 会把所在的整行变成代码块 / 标题 */
const ensureLineStart = (quill, index) => {
  if (atLineStart(quill, index)) return index
  quill.insertText(index, '\n', 'user')
  return index + 1
}

/** 块级格式；其余都算行内格式 */
const BLOCK_FORMATS = ['header', 'list', 'code-block', 'blockquote', 'indent', 'align']

/**
 * 插入后把光标从行内格式（行内代码 / 加粗 / 颜色等）里摘出来：
 * 光标默认继承前一个字符的格式，不清掉的话继续输入仍会落在 `` `...` `` 里。
 * 块级格式（标题 / 列表 / 代码块）保留——在代码块末尾继续写本来就该是代码。
 */
const clearInlineFormatAt = (quill, index) => {
  if (index <= 0) return
  const inherited = quill.getFormat(index - 1) || {}
  const inlineKeys = Object.keys(inherited).filter(key => !BLOCK_FORMATS.includes(key))
  if (inlineKeys.length === 0) return
  // formatText(index, 0, …) 只改文档、不改光标待输入格式；quill.format 才作用于当前选区
  quill.setSelection(index, 0, 'silent')
  inlineKeys.forEach(key => quill.format(key, false))
}

/**
 * 把一段 Markdown 转出的 Delta 插到光标处，并明确落好选区。
 * - 单段落、无块级格式：就地插行内内容，不切断当前行；
 * - 标题 / 列表 / 引用 / 代码块 / 多段：先断行再整块插入，光标停在该块末尾。
 *
 * @return 插入结束后的索引（供后续片段继续插入）
 */
const insertMarkdownDelta = (quill, index, delta) => {
  const hasBlockFormat = (op) => op.attributes
      && Object.keys(op.attributes).some(key => BLOCK_FORMATS.includes(key))

  // marked 会在段落 / 代码块后多带换行，Quill 的 convert 只会去掉一个。
  // 先把没有块级格式的尾随换行全部去掉，否则单段文本会被当成块插入，切断当前行。
  const trimmed = new Delta((delta.ops || []).map(op => ({...op})))
  while (trimmed.ops.length > 0) {
    const last = trimmed.ops[trimmed.ops.length - 1]
    if (typeof last.insert !== 'string' || !last.insert.endsWith('\n') || hasBlockFormat(last)) break
    const rest = last.insert.slice(0, -1)
    if (rest) last.insert = rest
    else trimmed.ops.pop()
  }

  const hasNewline = trimmed.ops.some(op => typeof op.insert === 'string' && op.insert.includes('\n'))
  const isPlainInline = !trimmed.ops.some(hasBlockFormat) && !hasNewline

  if (isPlainInline) {
    // 单段行内内容：插在光标处，不切断当前行
    quill.updateContents(new Delta().retain(index).concat(trimmed), 'user')
    const end = index + trimmed.length()
    quill.setSelection(end, 0, 'silent')
    clearInlineFormatAt(quill, end)
    return end
  }

  // 块级内容：先保证从行首开始，否则代码块 / 标题会把所在整行套上格式
  const start = ensureLineStart(quill, index)
  const last = trimmed.ops[trimmed.ops.length - 1]
  const endsWithNewline = last && typeof last.insert === 'string' && last.insert.endsWith('\n')
  const block = endsWithNewline ? trimmed : trimmed.concat(new Delta().insert('\n'))
  quill.updateContents(new Delta().retain(start).concat(block), 'user')
  // 停在最后一段的行尾：继续输入接在块内，回车才另起一段
  const end = start + block.length() - 1
  quill.setSelection(Math.max(start, end), 0, 'silent')
  clearInlineFormatAt(quill, Math.max(start, end))
  return start + block.length()
}

const insertMarkdown = (replaceAll) => {
  const html = markdownToHtml(markdownText.value)
  if (!html.trim()) {
    ElMessage.warning('还没有要转换的内容')
    return
  }
  const quill = currentQuill()
  if (!quill) return
  if (replaceAll) {
    quill.setContents([], 'user')
  }
  // 文档末尾是 Quill 的收尾换行，默认落点要取它前面
  let index = replaceAll ? 0 : (insertIndex === null ? Math.max(0, quill.getLength() - 1) : insertIndex)
  splitMarkdownTables(html).forEach((segment) => {
    if (segment.type === 'table') {
      // 表格是只读嵌入块，同样先保证从行首开始，避免和当前行粘在一起
      const start = ensureLineStart(quill, index)
      quill.insertEmbed(start, 'tableEmbed', sanitizeImportedHtml(segment.html), 'user')
      index = start + 1
      quill.setSelection(index, 0, 'silent')
    } else {
      index = insertMarkdownDelta(quill, index, quill.clipboard.convert(segment.html))
    }
  })
  markdownDialog.value = false
  markdownText.value = ''
}

// 工具栏：snow 默认配置之外补 6 档字号，以及「插入公式 / 导入 Markdown」两个自定义按钮。
// 这份配置走 quill-editor 的 `toolbar` prop——传对象时会被原样当作 modules.toolbar；
// 而 `modules` prop 是「按 {name, module} 注册第三方模块」的意思，把配置塞进去会让 new Quill() 起不来。
const quillToolbar = {
  container: [
    [{header: [1, 2, 3, 4, false]}],
    [{size: [...SIZE_OPTIONS, false]}],
    ['bold', 'italic', 'underline', 'strike'],
    [{color: []}, {background: []}],
    [{list: 'ordered'}, {list: 'bullet'}],
    [{indent: '-1'}, {indent: '+1'}],
    [{align: []}],
    ['blockquote', 'code-block', 'link', 'image'],
    ['formula', 'markdown'],
    ['clean']
  ],
  handlers: {
    formula: openFormulaDialog,
    markdown: openMarkdownDialog,
    image: openBodyImagePicker
  }
}

const validateContent = (rule, value, callback) => {
  if (!value || value.trim() === '' || value === '<p><br></p>' || value === '<p></p>') {
    callback(new Error('文章内容不能为空'))
  } else {
    const text = value.replace(/<[^>]+>/g, '').trim()
    if (text === '') {
      callback(new Error('文章内容不能为空'))
    } else {
      callback()
    }
  }
}

const articleModelRule = {
  title: [
    {required: true, message: '请输入标题', trigger: 'blur'},
    {min: 1, max: 30, message: '长度在 1 到 30 个字符', trigger: 'blur'},
    {pattern: /^\S(.*\S)?$/, message: '首尾不能是空格', trigger: 'blur'}
  ],
  content: [{validator: validateContent}],
  categoryId: [{required: true, message: '请选择分类！'}],
}

const conditions = ref({
  pageNum: null,
  pageSize: null,
  categoryId: null,
  state: null,
  search: null,
  searchType: 0,
  timeOrder: null   // 1 发布时间升序 / -1 降序 / null 默认；翻页与筛选都保留，重置才清
})

onMounted(() => {
  if (!checkType([0, 1])) router.push({name: "ErrorPage"})
  if (checkPersonInfo()) {
    // 分类下拉与文章列表互不依赖：分类失败不能把列表的遮罩一直挂在 loading
    getCategories()
    getArticles()
  } else {
    confirmCompleteProfile(router)
  }
})

const getCategories = async () => {
  try {
    const data = await getAllCategories()
    categories.value = data.data
  } catch (error) {
    ElMessage.error("数据获取失败！")
  }
}

/**
 * 就地新建分类：建完立即刷新下拉并选中，省去「存草稿 → 去分类页 → 再回来」。
 * 命名规则与分类管理页一致；重名判定在后端（分类名全局唯一），前端只如实显示原因。
 */
const quickAddCategory = () => {
  ElMessageBox.prompt("分类名称会直接展示给读者，1-20 个字符，首尾不能是空格。", "新建分类", {
    confirmButtonText: "创建",
    cancelButtonText: "取消",
    inputPlaceholder: "例如：读书笔记",
    inputValidator: (value) => {
      const name = (value || "").trim()
      if (!name) return "请输入分类名称"
      if (name.length > 20) return "分类名称长度需在 1 到 20 个字符"
      return true
    },
    center: true,
  }).then(async ({value}) => {
    const categoryName = value.trim()
    try {
      const res = await addCategory({categoryName, categoryAlias: ""})
      if (res.code !== 0) {
        ElMessage.error(errorText(res.message, "新建失败！"))
        return
      }
      // 新增接口不回传 id，刷新列表后按名字找回它并选中
      await getCategories()
      const created = categories.value.find((c) => c.categoryName === categoryName)
      if (created) {
        articleModel.value.categoryId = created.id
        await nextTick()
        articleModelRef.value?.validateField("categoryId")
      }
      ElMessage.success("分类已创建并选中")
    } catch (error) {
      ElMessage.error("新建失败！")
    }
  }).catch((action) => {
    // 校验不通过时 action 不是 'cancel'，别误报「已取消」
    if (action === "cancel") ElMessage.info("已取消！")
  })
}

const onSizeChange = (size) => {
  pageSize.value = size
  getArticles()
}
const onCurrentChange = (num) => {
  pageNum.value = num
  getArticles()
}

/** 竞态守卫：只有「最后一次」请求的响应允许落地，迟到的旧响应直接丢弃 */
let listRequestSeq = 0

const getArticles = async () => {
  const seq = ++listRequestSeq
  isLoading.value = true
  conditions.value.pageNum = pageNum.value
  conditions.value.pageSize = pageSize.value
  try {
    const userType = userInfoStore().type
    let data;
    if (userType === 0) data = await getArticleWithConditionsMaster(conditions.value)
    else data = await getArticleWithConditions(conditions.value)
    if (seq !== listRequestSeq) return
    if (data.code === 0) {
      articles.value = data.data.items
      total.value = data.data.total
    } else {
      articles.value = []
      total.value = 0
    }
  } catch (error) {
    ElMessage.error("数据获取失败！")
  } finally {
    setTimeout(() => {
      isLoading.value = false
    }, 100)
  }
}

/** 只清条件与分页、不发请求：抽屉开关这类「不该动列表」的场景用它 */
const resetConditions = () => {
  conditions.value = {
    pageNum: null, pageSize: null, categoryId: null, state: null, search: null, searchType: 0, timeOrder: null
  }
  pageNum.value = 1
  pageSize.value = 5
  if (conditionRef.value) conditionRef.value.resetFields()
  // 表头的排序箭头也要一起清，否则会出现「数据是默认序、箭头还亮着」
  tableRef.value?.clearSort()
}

/** 搜索框的「重置」按钮：清空条件后重新查询 */
const reset = async () => {
  resetConditions()
  await getArticles()
}

/** 查询：换了条件就回第 1 页——旧页码在新结果集里大概率是空页 */
const searchArticles = () => {
  pageNum.value = 1
  getArticles()
}

/** 发布时间排序：只认升/降两态，翻页与筛选都带着走；重置时由 resetConditions 清掉 */
const onSortChange = ({prop, order}) => {
  if (prop !== 'createTime') return
  const next = order === 'ascending' ? 1 : order === 'descending' ? -1 : null
  // clearSort() 也会触发一次事件；状态没变就别重复请求
  if (conditions.value.timeOrder === next) return
  conditions.value.timeOrder = next
  pageNum.value = 1
  getArticles()
}

const revokeCoverPreview = () => {
  if (coverPreviewUrl.value) {
    URL.revokeObjectURL(coverPreviewUrl.value)
    coverPreviewUrl.value = ''
  }
}

/**
 * 选中封面文件：先按 3:2 裁剪，产物只做本地预览、不发任何请求。
 * 真正的上传发生在提交文章时，这样用户中途放弃就不会在服务端留下垃圾对象。
 */
const onCoverChange = (file) => {
  if (!file || !file.raw) return
  // 非动图会先裁剪，按原图上限校验；动图跳过裁剪，仍按产物上限
  const limit = file.raw.type === 'image/gif' ? MAX_IMAGE_SIZE : MAX_SOURCE_IMAGE_SIZE
  if (!checkImageFile(file.raw, limit)) {
    if (coverRef.value) coverRef.value.clearFiles()
    return
  }
  // 动图经 canvas 会被拍成静态图，跳过裁剪直接用原图
  if (file.raw.type === 'image/gif') {
    ElMessage.info("动图不做裁剪，直接使用原图")
    applyCoverFile(file.raw)
    return
  }
  cropperRef.value?.open(file.raw)
}

/** 把（裁剪后或跳过的）封面文件落进本地状态 */
const applyCoverFile = (raw) => {
  revokeCoverPreview()
  pendingCover.value = raw
  coverPreviewUrl.value = URL.createObjectURL(raw)
  articleModel.value.coverImgSrc = coverPreviewUrl.value
}

 /** 删除封面：只清本地状态，提交时由后端删除对象 */
const cleanCover = () => {
  ElMessageBox.confirm("确认删除该封面? 保存后生效。", "警告", {
    confirmButtonText: "确认",
    cancelButtonText: "取消",
    type: "warning",
    buttonSize: "default"
  }).then(() => {
    revokeCoverPreview()
    pendingCover.value = null
    articleModel.value.coverImgSrc = ''
    // 空串表示「删除封面」；后端在写库成功后才删对象
    articleModel.value.coverImg = ''
    if (coverRef.value) coverRef.value.clearFiles()
  })
}

/** 只清稿件状态：不碰抽屉开关，也不动列表的筛选与分页（T27） */
const resetArticleForm = () => {
  errorList.value = {}
  articleModel.value = {title: '', categoryId: '', coverImgSrc: '', coverImg: '', content: '', state: ''}
  revokeCoverPreview()
  pendingCover.value = null
  if (articleModelRef.value) articleModelRef.value.resetFields()
  if (coverRef.value) coverRef.value.clearFiles()
  const quill = currentQuill()
  if (quill) quill.setContents([])
}

/** 关抽屉：先落开关再清表单，清稿过程中出任何问题都不会把抽屉卡在打不开的状态 */
const closeDrawer = () => {
  visibleDrawer.value = false
  resetArticleForm()
  cancelVersionWatch()
  versionConflict.value = ''
  // 抽屉确认关闭（含保存成功）之后，本地草稿就没意义了
  cancelDraftSave()
  clearDraft()
}

const currentUsername = () => userInfoStore().username || ''

let draftTimer = null

/** 把当前表单写成草稿；标题与正文都空时 saveDraft 会自行清掉旧草稿 */
const writeDraft = () => {
  draftTimer = null
  saveDraft({
    username: currentUsername(),
    id: articleModel.value.id,
    title: articleModel.value.title,
    categoryId: articleModel.value.categoryId,
    content: articleModel.value.content
  })
}

const cancelDraftSave = () => {
  if (draftTimer) {
    clearTimeout(draftTimer)
    draftTimer = null
  }
}

// 编辑中防抖落草稿：不拦刷新，只保证刷新后回来还在
const scheduleDraftSave = () => {
  cancelDraftSave()
  draftTimer = setTimeout(writeDraft, 2000)
}

watch(() => [articleModel.value.title, articleModel.value.categoryId, articleModel.value.content], () => {
  if (visibleDrawer.value) {
    scheduleDraftSave()
  }
})

// 关页 / 刷新前，把还压在防抖里的最后几个字补写一次
window.addEventListener('beforeunload', writeDraft)
// 会话过期会被跳去登录：先把编辑中的内容落草稿，回来还能恢复
const flushDraftOnExpire = () => {
  cancelDraftSave()
  writeDraft()
}
window.addEventListener('auth:expired', flushDraftOnExpire)
onBeforeUnmount(() => {
  cancelDraftSave()
  window.removeEventListener('beforeunload', writeDraft)
  window.removeEventListener('auth:expired', flushDraftOnExpire)
})

/** 「几分钟前」：草稿提示里用，超过一天就直接给时间 */
const draftAgeText = (savedAt) => {
  const minutes = Math.floor((Date.now() - savedAt) / 60000)
  if (minutes < 1) return '刚刚'
  if (minutes < 60) return `${minutes} 分钟前`
  const hours = Math.floor(minutes / 60)
  return hours < 24 ? `${hours} 小时前` : new Date(savedAt).toLocaleString()
}

/** 点「添加文章」时问一句要不要恢复（改稿路径不调用，理由见 openEditDrawer）；选「丢弃」就清掉。只填表单字段，不改当前是新增还是修改 */
const offerDraftRestore = () => {
  const draft = loadDraft(currentUsername())
  if (!draft) {
    return
  }
  // 草稿可能是另一篇的（先改了 A 没提交，又点了 B 的修改）：先讲明，别糊里糊涂覆盖
  const foreign = draft.id && articleModel.value.id && String(draft.id) !== String(articleModel.value.id)
  ElMessageBox.confirm(
      `${draftAgeText(draft.savedAt)}留下一份未提交的草稿${draft.title ? `：「${draft.title}」` : ''}，要恢复吗？`
      + (foreign ? '（这份草稿来自另一篇文章）' : ''), '恢复草稿', {
        confirmButtonText: '恢复',
        cancelButtonText: '丢弃',
        type: 'info'
      }).then(() => {
    articleModel.value.title = draft.title
    articleModel.value.categoryId = draft.categoryId
    articleModel.value.content = draft.content
    ElMessage.success('已恢复草稿；封面如果选过，需要重新选择')
  }).catch(() => {
    clearDraft()
  })
}

const handleEditorBlur = () => {
  nextTick(() => {
    if (articleModelRef.value) articleModelRef.value.validateField('content')
  })
}

// 命中违禁词时后端不再驳回，而是转入待审；只有站长会看到提示——
// 对普通作者保持静默，否则等于把词表逐条告诉他。
const alertSensitiveHit = (data) => {
  if (!data || !data.sensitiveHit || userInfoStore().type !== 0) return
  const words = data.sensitiveWords ? `：${data.sensitiveWords}` : ''
  ElMessageBox.alert(
      `标题或正文命中了违禁词${words}。这篇文章已转入「待审核」，可在「审核中心」处理。`,
      "命中违禁词",
      {confirmButtonText: "知道了", type: "warning"}
  ).catch(() => {
  })
}

/**
 * 处理后端返回的字段错误。
 *
 * title 会显示在标题输入框下方，其余字段（content / state / categoryId …）
 * 页面上根本没有可绑的位置——只塞进 errorList 就等于静默丢弃，
 * 用户点完提交什么都不会发生，也看不到为什么。这里统一补一次提示。
 */
const handleSubmitError = (message) => {
  // 极少数路径仍可能给一段纯文本（如参数解析失败）：不能按字段展开，否则会弹出「文；章；…」乱码
  if (typeof message === 'string') {
    ElMessage.error(message)
    return
  }
  const msg = message || {}
  errorList.value = msg
  const shown = []
  Object.keys(msg).forEach((field) => {
    if (field === 'title') return          // 已有 :error 绑定，就地显示
    const text = msg[field]
    if (text && !shown.includes(text)) shown.push(text)
  })
  if (shown.length) {
    ElMessage.error(shown.join('；'))
  }
}

// 保存中锁：慢网下单次点击也会走很久，禁掉重复提交
const submitting = ref(false)

const addOrUpdateArticle = async (state) => {
  // 锁要在任何 await 之前置上：validate 本身是异步的，晚一步两次点击就都能进来
  if (submitting.value) return
  submitting.value = true
  cancelVersionWatch()
  try {
    errorList.value = {}
    // 图片超限直接拦在本地：发出去也只会被后端拒，还白传几 MB
    const bodyImageError = bodyImageLimitError(measureBodyImages(articleModel.value.content), 0, 0)
    if (bodyImageError) {
      ElMessage.warning(`${bodyImageError}，请删减后再保存`)
      return
    }
    if (state !== 0) {
      if (userInfoStore().type !== 0) articleModel.value.state = 2
      else articleModel.value.state = 1
    } else articleModel.value.state = state
    // validate() 不传回调返回 Promise（对象恒真），必须 await：否则标题空、未选分类照样发请求
    const valid = await articleModelRef.value.validate().catch(() => false)
    if (!valid) return
    if (drawerTitle.value === '添加文章') {
      try {
        const resultData = await addArticleService(articleModel.value, pendingCover.value)
        if (resultData.code === 0) {
          ElMessage.success("添加成功！")
          alertSensitiveHit(resultData.data)
          closeDrawer()
          await getArticles()
        } else {
          handleSubmitError(resultData.message)
        }
      } catch (error) {
        ElMessage.error("添加失败！服务端响应失败！")
      }
    } else if (drawerTitle.value === '修改文章') {
      try {
        const resultData = await updateArticleService(articleModel.value, pendingCover.value)
        if (resultData.code === 0) {
          ElMessage.success("修改成功！")
          alertSensitiveHit(resultData.data)
          closeDrawer()
          await getArticles()
        } else {
          handleSubmitError(resultData.message)
          // 失败多半是版本对不上：立刻核对一次，把冲突横幅亮出来，不必等下一轮轮询
          await checkVersionConflict(true)
        }
      } catch (error) {
        ElMessage.error("修改失败！服务端响应失败！")
        await checkVersionConflict(true)
      }
    } else {
      ElMessage.error("未知操作！")
    }
  } finally {
    submitting.value = false
    if (visibleDrawer.value && !versionConflict.value) watchArticleVersion()
  }
}

const openAddDrawer = () => {
  resetArticleForm()
  drawerTitle.value = '添加文章'
  visibleDrawer.value = true
  offerDraftRestore()
}
const openEditDrawer = async (row) => {
  resetArticleForm()
  drawerTitle.value = '修改文章'
  articleModel.value = JSON.parse(JSON.stringify(row))
  visibleDrawer.value = true
  // 改稿路径不弹草稿提示：草稿仍留着，下次点「添加文章」时再问，别干扰编辑
  watchArticleVersion()
}

// 编辑中轮询版本：站长在另一端审核完毕 / 另一台设备保存过时尽早拦下，避免写完才发现保存不了
const versionConflict = ref('')
let stopVersionWatch = null
const cancelVersionWatch = () => {
  if (stopVersionWatch) {
    stopVersionWatch()
    stopVersionWatch = null
  }
}
/** 核对一次版本；发现变化就点亮冲突横幅（silent=true 时不再额外弹提示） */
const checkVersionConflict = async (silent = false) => {
  const id = articleModel.value.id
  const baseVersion = articleModel.value.version
  if (id == null || baseVersion == null) return false
  const res = await getArticleVersionService(id)
  if (res.code !== 0 || !res.data || res.data.version === baseVersion) return false
  versionConflict.value = res.data.state === 2
      ? '这篇文章在别处被修改过（可能来自另一台设备），当前内容无法再保存。请先复制需要保留的内容，再刷新列表。'
      : '这篇文章刚被站长审核过（已通过或驳回），当前内容无法再保存。请先复制需要保留的内容，再刷新列表。'
  cancelVersionWatch()
  if (!silent) {
    ElMessage.warning('检测到文章版本已变化')
  }
  return true
}

const watchArticleVersion = () => {
  cancelVersionWatch()
  versionConflict.value = ''
  if (articleModel.value.id == null || articleModel.value.version == null) return
  stopVersionWatch = startVersionWatch(() => checkVersionConflict(false))
}
const copyArticleBody = async () => {
  const html = articleModel.value.content || ''
  const text = new DOMParser().parseFromString(html, 'text/html').body.innerText
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('正文已复制到剪贴板')
  } catch {
    ElMessage.warning('复制失败，请手动选中正文复制')
  }
}
const reloadAfterConflict = async () => {
  closeDrawer()
  await getArticles()
  ElMessage.info('列表已刷新，请重新打开文章')
}

const beforeCloseDrawer = () => {
  ElMessageBox.confirm("这会清空所有待提交数据！", "确定关闭窗口吗？", {
    confirmButtonText: "确认",
    cancelButtonText: "取消",
    type: "warning",
    buttonSize: "default"
  }).then(async () => {
    // 封面此时还在浏览器里，没有产生任何服务端对象，直接清本地即可
    closeDrawer()
    ElMessage.success("数据已清空！")  }).catch(() => {
    ElMessage.info("取消关闭！")
  })
}

const deleteArticle = (id, createUser) => {
  ElMessageBox.confirm("确认删除该文章吗？", "警告", {
    confirmButtonText: "确认",
    cancelButtonText: "取消",
    type: "warning",
    buttonSize: "default"
  }).then(async () => {
    try {
      // 删别人的文章要站长密码；这条分支自己收尾，不能放任执行继续往下再删一次
      if (createUser !== userInfoStore().nickname) {
        let pass
        try {
          pass = (await promptMasterPassword()).value
        } catch (e) {
          ElMessage.info("取消删除！")
          return
        }
        const result = await deleteArticleService(id, `${pass}`)
        if (result.code === 0) {
          ElMessage.success("删除成功！")
          await refreshAfterDelete()
        } else {
          ElMessage.error(errorText(result.message, "删除失败！"))
        }
        return
      }
      const result = await deleteArticleService(id, "")
      if (result.code === 0) {
        ElMessage.success("删除成功！")
        await refreshAfterDelete()
      } else ElMessage.error(errorText(result.message, "删除失败！"))
    } catch (error) {
      ElMessage.error("服务端响应失败！")
    }
  }).catch(() => {
    ElMessage.info("取消删除！")
  })
}

/** 删除后只刷新当前页；删掉的正好是这页最后一条时回退一页，否则会停在空页上 */
const refreshAfterDelete = async () => {
  if (articles.value.length === 1 && pageNum.value > 1) {
    pageNum.value -= 1
  }
  await getArticles()
}
</script>

<template>
  <div class="article-manage-container">
    <PageHeader title="文章管理" subtitle="在这里发布和管理您的所有创作内容">
      <template #actions>
        <el-button type="primary" :icon="Plus" size="large" @click="openAddDrawer">添加文章</el-button>
      </template>
    </PageHeader>

    <div class="search-bar">
      <el-form inline ref="conditionRef" :model="conditions">
        <el-form-item label="文章分类">
          <el-select style="width: 140px" placeholder="请选择" v-model="conditions.categoryId" clearable>
            <el-option :value="-1" label="未分类" style="color: #f56c6c"></el-option>
            <el-option v-for="c in categories" :key="c.id" :label="c.categoryName" :value="c.id"></el-option>
          </el-select>
        </el-form-item>

        <el-form-item label="发布状态">
          <el-select style="width:120px" placeholder="请选择" v-model="conditions.state" clearable>
            <el-option label="草稿" value="0"></el-option>
            <el-option label="已发布" value="1"></el-option>
            <el-option label="待审核" value="2"></el-option>
            <el-option label="已驳回" value="3"></el-option>
          </el-select>
        </el-form-item>

        <el-form-item label="搜索">
          <el-switch
              v-model="conditions.searchType"
              v-if="userInfoStore().type===0"
              size="default"
              active-value="1"
              inactive-value="0"
              active-text="作者"
              inactive-text="标题"
              style="padding-right: 10px"
          />
          <el-input style="width:220px" :prefix-icon="Search" placeholder="关键词"
                    v-model="conditions.search"
                    clearable/>
        </el-form-item>


        <el-form-item>
          <el-button type="primary" @click="searchArticles">查询</el-button>
          <el-button @click="reset()">重置</el-button>
        </el-form-item>
      </el-form>
    </div>
    <div class="table-wrapper" v-loading="isLoading" element-loading-text="正在为您加载文章列表...">
        <el-table ref="tableRef" :data="articles" style="width: 100%" class="modern-table"
                  @sort-change="onSortChange">
          <el-table-column label="封面图" width="200">
            <template #default="scope">
              <div class="pic_box">
                <el-image
                    class="full-img"
                    :src="scope.row.coverThumbSrc == null ? cover : scope.row.coverThumbSrc"
                    fit="contain"
                >
                  <template #error>
                    <div class="image-slot">
                      <el-icon>
                        <Picture/>
                      </el-icon>
                    </div>
                  </template>
                </el-image>
              </div>
            </template>
          </el-table-column>

          <el-table-column label="状态" width="130">
            <template #default="scope">
              <div class="state-cell">
                <el-tag v-if="scope.row.state === 0" type="primary" disable-transitions>草稿</el-tag>
                <el-tag v-else-if="scope.row.state === 1" type="success" disable-transitions>发布</el-tag>
                <el-tag v-else-if="scope.row.state === 2" type="warning" disable-transitions>待审核</el-tag>
                <el-tooltip v-else-if="scope.row.state === 3" placement="top"
                            :disabled="!scope.row.rejectReason"
                            :content="'驳回理由：' + (scope.row.rejectReason || '')">
                  <el-tag type="danger" disable-transitions>已驳回</el-tag>
                </el-tooltip>
                <el-tag v-else type="info">未知状态</el-tag>
                <!-- 命中标记只由后端回给站长：作者侧拿不到这个字段，因此不会显示 -->
                <el-tag v-if="scope.row.sensitiveHit === 1" type="danger" effect="dark" disable-transitions>命中违禁词</el-tag>
              </div>
            </template>
          </el-table-column>

          <el-table-column label="文章标题（点击预览）" min-width="360">
            <template #default="{row}">
              <span class="table-article-title" @click="openPreview(row)">{{ row.title }}</span>
            </template>

          </el-table-column>

          <el-table-column label="分类" width="140">
            <template #default="{row}">
              <el-tag v-if="row.categoryName !== '未分类'" effect="plain" disable-transitions>{{
                  row.categoryName
                }}
              </el-tag>
              <el-tag v-else type="warning" effect="plain" disable-transitions>{{ row.categoryName }}</el-tag>
            </template>
          </el-table-column>

          <el-table-column v-if="userInfoStore().type === 0" label="作者" width="220">
            <template #default="{row}">
              <div class="creator-tag" :class="{ 'is-me': row.createUserName === userInfoStore().nickname }">
                <el-icon v-if="row.createUserName === userInfoStore().nickname">
                  <UserFilled/>
                </el-icon>
                <span>{{ row.createUserName }}</span>
              </div>
            </template>
          </el-table-column>

          <el-table-column label="发布时间" prop="createTime" width="260" sortable="custom"
                           :sort-orders="['ascending', 'descending']">
            <template #default="scope">
              <div class="time-column">
                <div class="main-time">
                  <el-icon>
                    <Timer style="padding-bottom: 2px"/>
                  </el-icon>
                  <span>{{ scope.row.createTime }}</span>
                </div>
                <div class="sub-time">
                  最后更新: {{ scope.row.updateTime || '暂无' }}
                </div>
              </div>
            </template>
          </el-table-column>

          <el-table-column label="操作" fixed="right" width="190">
            <template #default="{ row }">
              <div class="action-cell">
                <el-tooltip content="编辑文章" placement="top" :enterable="false">
                  <el-button :icon="Edit" v-if="userInfoStore().nickname === row.createUserName" circle plain
                             type="primary" @click="openEditDrawer(row)"></el-button>
                </el-tooltip>
                <el-tooltip content="历史版本" placement="top" :enterable="false">
                  <el-button :icon="Clock" v-if="userInfoStore().nickname === row.createUserName && row.contentVersion > 0"
                             circle plain @click="openHistory(row)"></el-button>
                </el-tooltip>
                <el-tooltip content="删除该文章" placement="top" :enterable="false">
                  <el-button :icon="Delete" circle plain type="danger"
                             @click="deleteArticle(row.id,row.createUserName)"></el-button>
                </el-tooltip>
              </div>
            </template>
          </el-table-column>

          <template #empty>
            <el-empty description="暂未发现符合条件的文章" :image-size="100"/>
          </template>
        </el-table>

        <div class="pagination-footer">
          <el-pagination
              v-model:current-page="pageNum"
              v-model:page-size="pageSize"
              :page-sizes="[5, 10, 15, 20]"
              layout="total, sizes, prev, pager, next, jumper"
              background
              :total="total"
              @size-change="onSizeChange"
              @current-change="onCurrentChange"
          />
        </div>
    </div>

    <el-drawer v-model="visibleDrawer" :title="drawerTitle" direction="rtl" size="55%"
               class="article-drawer" append-to-body
               :before-close="beforeCloseDrawer">
      <!-- 被驳回的稿子打开编辑时，把理由摆在最上面：作者改的就是这里 -->
      <el-alert v-if="drawerTitle === '修改文章' && articleModel.state === 3 && articleModel.rejectReason"
                type="warning" :closable="false" show-icon style="margin-bottom: 12px"
                :title="'驳回理由：' + articleModel.rejectReason"/>
      <!-- 版本冲突：站长在另一端审完了 / 另一台设备保存过，继续编辑也保存不了 -->
      <el-alert v-if="versionConflict" type="error" :closable="false" show-icon
                style="margin-bottom: 12px" :title="versionConflict">
        <div class="version-conflict-actions">
          <el-button size="small" @click="copyArticleBody">复制正文</el-button>
          <el-button size="small" type="primary" @click="reloadAfterConflict">刷新并关闭</el-button>
        </div>
      </el-alert>
      <el-form :model="articleModel" ref="articleModelRef" :rules="articleModelRule" label-position="top">
        <el-row :gutter="20">
          <el-col :span="16">
            <el-form-item label="文章标题" prop="title" :error="errorList.title">
              <el-input v-model="articleModel.title" maxlength="30" show-word-limit
                        placeholder="一个好标题是文迹之旅的第一步"></el-input>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="文章分类" prop="categoryId">
              <div style="display: flex; gap: 8px; width: 100%">
                <el-select placeholder="请选择" v-model="articleModel.categoryId" style="width: 100%"
                           popper-class="category-select-dropdown">
                  <el-option v-for="c in categories" :key="c.id" :label="c.categoryName" :value="c.id"></el-option>
                </el-select>
                <el-button :icon="Plus" @click.prevent="quickAddCategory">新建</el-button>
              </div>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="封面管理（按 3:2 裁剪，保存文章时一并上传）">
          <div class="cover-upload-wrapper">
            <el-upload
                ref="coverRef"
                class="avatar-uploader"
                :auto-upload="false"
                :show-file-list="false"
                accept="image/*"
                :before-upload="(f) => checkImageFile(f, MAX_SOURCE_IMAGE_SIZE)"
                :on-change="onCoverChange"
            >
              <div v-if="articleModel.coverImgSrc" class="cover-preview">
                <img :src="articleModel.coverImgSrc" class="avatar" alt="封面预览"/>
                <div class="overlay">
                  <el-icon>
                    <Edit/>
                  </el-icon>
                  <span>更换封面</span></div>
              </div>
              <el-icon v-else class="avatar-uploader-icon">
                <Plus/>
              </el-icon>
            </el-upload>
            <el-button v-if="articleModel.coverImgSrc" type="danger" plain @click="cleanCover">删除封面</el-button>
          </div>
        </el-form-item>

        <el-form-item label="文章正文" prop="content" required :error="errorList.content">
          <div class="editor-container" ref="editorContainerRef">
            <quill-editor
                ref="quillEditorRef"
                theme="snow"
                :toolbar="quillToolbar"
                v-model:content="articleModel.content"
                contentType="html"
                @ready="onQuillReady"
                @blur="handleEditorBlur"
            />
            <div class="editor-footer">
              <span class="word-count">字数 {{ wordCount }}</span>
              <SessionExpiryChip/>
              <span
                  v-if="bodyImageStats.count"
                  class="body-image-meter"
                  :class="{'is-near-limit': bodyImageNearLimit}"
              >
                图片 {{ bodyImageStats.count }} 张 · 合计 {{ formatImageSize(bodyImageStats.totalBytes) }} / {{ BODY_IMAGE_TOTAL_MAX_TEXT }}
              </span>
            </div>
          </div>
        </el-form-item>
      </el-form>

      <template #footer>
        <div class="drawer-footer">
          <el-button type="info" :disabled="Boolean(versionConflict) || submitting" :loading="submitting"
                     @click="addOrUpdateArticle(0)" round size="large">存为草稿</el-button>
          <el-button type="primary" :disabled="Boolean(versionConflict) || submitting" :loading="submitting"
                     @click="addOrUpdateArticle(1)" round size="large">立即发布</el-button>
        </div>
      </template>
    </el-drawer>
    <el-drawer
        v-model="previewDrawer"
        :title="historyMode ? '历史版本' : '文章预览'"
        direction="rtl"
        :size="historyMode ? '68%' : '55%'"
        :class="['article-drawer', { 'is-history-drawer': historyMode }]"
        append-to-body
        custom-class="modern-preview-drawer"
    >
      <div v-loading="historyMode && historyLoading" :class="historyMode ? 'history-layout' : 'preview-wrapper'">
        <div :class="historyMode ? 'history-reader' : 'preview-reader'">
          <div class="preview-container">
            <h1 class="article-title">{{ previewData.title }}</h1>

            <div class="article-meta">
              <div class="meta-left">
            <span class="meta-item author">
              <el-icon><User/></el-icon> {{ previewData.createUserName }}
            </span>
                <span class="meta-item time">
              <el-icon><Calendar/></el-icon> {{ previewData.createTime }}
            </span>
              </div>
              <div class="meta-right">
                <el-tag size="small" effect="plain" round>{{ previewData.categoryName }}</el-tag>
                <el-tag v-if="previewData.state === 0" type="primary" size="small" round effect="dark">草稿</el-tag>
                <el-tag v-else-if="previewData.state === 1" type="success" size="small" round effect="dark">发布</el-tag>
                <el-tag v-else-if="previewData.state === 2" type="warning" size="small" round effect="dark">待审核</el-tag>
                <el-tag v-else-if="previewData.state === 3" type="danger" size="small" round effect="dark">已驳回</el-tag>
                <el-tag v-else type="info" size="small" round effect="dark">未知状态</el-tag>
              </div>
            </div>

            <el-alert
                v-if="previewData.sensitiveHit === 1"
                type="error"
                :closable="false"
                show-icon
                class="sensitive-alert"
                title="命中违禁词：已取消直接发布，转入待审核并排在最前"
            >
              <template #default>命中的词：{{ previewData.sensitiveWords || '（未记录）' }}</template>
            </el-alert>

            <el-divider/>
            <div ref="previewContentRef" class="article-content ql-editor" v-html="previewData.content"></div>
          </div>
        </div>

        <!-- 时光机：右侧可折叠 Git 风格纵向时间线（只列已发布过的版本） -->
        <aside v-if="historyMode" class="history-sidebar" :class="{ 'is-collapsed': historySidebarCollapsed }">
          <div class="history-sidebar-header">
            <template v-if="!historySidebarCollapsed">
              <div class="history-sidebar-title">
                <span>版本轨迹</span>
                <span class="history-count-badge">{{ historyItems.length }}</span>
              </div>
              <el-tooltip content="收起" placement="left" :enterable="false">
                <el-button
                    text
                    size="small"
                    class="history-collapse-btn"
                    :icon="DArrowRight"
                    @click="historySidebarCollapsed = true"
                />
              </el-tooltip>
            </template>
            <template v-else>
              <el-tooltip content="展开" placement="left" :enterable="false">
                <el-button
                    text
                    size="small"
                    class="history-collapse-btn"
                    :icon="DArrowLeft"
                    @click="historySidebarCollapsed = false"
                />
              </el-tooltip>
            </template>
          </div>

          <div
              v-if="historySidebarCollapsed"
              class="history-collapsed-strip"
              @click="historySidebarCollapsed = false"
          >
            <span class="history-collapsed-label">时光机 - Version {{ historyVersion ?? '-' }}</span>
          </div>

          <div v-else class="history-timeline">
            <div
                v-for="item in reversedHistoryItems"
                :key="item.contentVersion"
                class="history-node"
                :class="{ 'is-active': item.contentVersion === historyVersion, 'is-current': item.current }"
                @click="showHistoryVersion(item.contentVersion)"
                @mouseenter="onHistoryNodeEnter"
                @mouseleave="onHistoryNodeLeave"
            >
              <div class="history-rail" aria-hidden="true">
                <span class="history-line history-line-top"></span>
                <span class="history-dot"></span>
                <span class="history-line history-line-bottom"></span>
              </div>
              <div class="history-card">
                <div v-if="item.current" class="history-node-head">
                  <el-tag size="small" type="success" effect="plain">当前</el-tag>
                </div>
                <div class="history-node-title">
                  <span class="history-node-title-text">{{ item.title || '（无标题）' }}</span>
                </div>
                <div class="history-node-time">{{ item.savedAt || '—' }}</div>
              </div>
            </div>
          </div>
        </aside>
      </div>

      <!-- 历史只读：不提供恢复入口，避免借历史改变线上内容 -->
      <template v-if="historyMode" #footer>
        <div class="history-footer">
          <span class="history-hint">历史版本仅供查看</span>
        </div>
      </template>

      <!-- 审核动作已收进「审核中心」，这里只留预览 -->
    </el-drawer>

    <ImageCropper ref="cropperRef" v-bind="CROP_PRESETS.cover" @confirm="applyCoverFile"/>

    <el-dialog v-model="formulaDialog" title="插入公式" width="520px" append-to-body>
      <el-input v-model="formulaTex" type="textarea" :rows="3"
                placeholder="只写 LaTeX 本体，例如 \frac{1}{2} 或 \sum_{i=1}^{n} i"/>
      <div class="formula-preview">
        <span class="formula-preview-label">预览</span>
        <div v-if="formulaPreview" class="formula-preview-body" v-html="formulaPreview"></div>
        <span v-else class="formula-empty">输入 LaTeX 后这里实时显示</span>
      </div>
      <el-radio-group v-model="formulaDisplay" size="small">
        <el-radio-button :value="false">行内</el-radio-button>
        <el-radio-button :value="true">独立一行</el-radio-button>
      </el-radio-group>
      <template #footer>
        <el-button @click="formulaDialog = false">取消</el-button>
        <el-button type="primary" @click="insertFormula">插入</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="markdownDialog" title="导入 Markdown" width="640px" append-to-body>
      <el-input v-model="markdownText" type="textarea" :rows="10"
                placeholder="把 Markdown 粘进来，确认后转成正文格式；公式写成 $..$ 或 $$..$$ 即可"/>
      <template #footer>
        <el-button @click="markdownDialog = false">取消</el-button>
        <el-button @click="insertMarkdown(false)">插入到光标处</el-button>
        <el-button type="primary" @click="insertMarkdown(true)">替换整篇正文</el-button>
      </template>
    </el-dialog>
  </div>
</template>
<style>
.category-select-dropdown .el-select-dropdown__list {
  max-height: 200px;
}
</style>
<style lang="scss" scoped>
.article-manage-container {
  display: flex;
  flex-direction: column;
  gap: 20px;
  animation: fadeIn 0.5s ease-out;
}


/* 搜索栏背景微调，确保各页面色值统一 */
.search-bar {
  background: var(--at-bg-stat);
  border: 1px solid var(--at-border-warm);
  padding: 10px 20px 2px;
  border-radius: 8px;
  margin-bottom: 10px;
}

/* 状态与命中标记竖排、左对齐：并排时「命中违禁词」会被挤到换行，看着像没对齐 */
.state-cell {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
}

.pic_box {
  width: 130px;
  height: 75px;
  border-radius: 6px;
  overflow: hidden;
  border: 1px solid var(--at-border-warm);

  .full-img {
    width: 100%;
    height: 100%;
    transition: transform 0.3s ease;

    &:hover {
      transform: scale(1.08);
    }
  }

  .image-slot {
    display: flex;
    justify-content: center;
    align-items: center;
    width: 100%;
    height: 100%;
    background: var(--at-bg-stat);
    color: var(--at-text-secondary);
  }
}

.table-article-title {
  font-weight: 600;
  color: var(--at-text-main);
  font-size: 15px;
  transition: color 0.18s;

  &:hover {
    color: var(--at-celadon);
    cursor: pointer;
  }
}

.time-column {
  .main-time {
    font-size: 14px;
    display: flex;
    align-items: center;
    gap: 5px;
    color: var(--at-text-main);
    font-weight: 500;
  }

  .sub-time {
    font-size: 11px;
    color: var(--at-text-secondary);
    margin-top: 4px;
  }
}

.status-badge {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 4px;
  border: #e1e1e1 1px solid;

  &.is-active {
    background: #f0f9eb;
    color: #74c34d;
  }

  &.is-draft {
    background: #fdf6ec;
    color: #eda434;
  }
}

.action-cell {
  display: flex;
  gap: 8px;
}


.editor-container {
  width: 100%;
  border: 1px solid var(--at-border-warm);
  border-radius: 4px;

  :deep(.ql-toolbar) {
    position: sticky;
    /* 抽屉内容区自带 --el-drawer-padding-primary 的上内边距：负偏移让吸顶时压到滚动区顶边，
       否则上沿会露出一条正文 */
    top: calc(-1 * var(--el-drawer-padding-primary, 20px));
    z-index: 10;
    border: none;
    border-bottom: 1px solid var(--at-border-warm);
    background: var(--at-bg-stat);
    box-shadow: 0 2px 6px rgba(0, 0, 0, 0.04);

    button,
    .ql-picker-label {
      border-radius: 4px;
      color: var(--at-text-regular);

      &:hover,
      &:focus {
        background: var(--at-bg-tint) !important;
      }

      &.ql-active {
        background: var(--at-celadon-tag-bg) !important;
      }
    }

    .ql-picker-options {
      background-color: var(--at-bg-card) !important;
      border: 1px solid var(--at-border-warm) !important;

      .ql-picker-item:hover {
        background: var(--at-bg-tint) !important;
      }
      .ql-picker-item.ql-selected {
        background: var(--at-celadon-tag-bg) !important;
      }
    }

    .ql-stroke {
      stroke: var(--at-text-regular) !important;
    }
    .ql-fill {
      fill: var(--at-text-regular) !important;
    }
    .ql-picker {
      color: var(--at-text-regular) !important;
    }

    button:hover .ql-stroke,
    button.ql-active .ql-stroke,
    .ql-picker-label:hover .ql-stroke,
    .ql-picker-label.ql-active .ql-stroke {
      stroke: var(--at-celadon) !important;
    }

    button:hover .ql-fill,
    button.ql-active .ql-fill,
    .ql-picker-label:hover .ql-fill,
    .ql-picker-label.ql-active .ql-fill {
      fill: var(--at-celadon) !important;
    }

    button:hover,
    button.ql-active,
    .ql-picker-label:hover,
    .ql-picker-label.ql-active {
      color: var(--at-celadon) !important;
    }

    /* 只有 markdown 按钮需要自己画图标：Quill 的内置图标表里没有它（formula / clean 都有 SVG），
       再给 formula 补一个就成两个图标叠在一起了 */
    button.ql-markdown {
      display: inline-flex;
      align-items: center;      /* 文字图标按按钮盒子居中，别跟着行盒往下沉 */
      justify-content: center;
      padding: 0;
    }

    .ql-markdown::before {
      content: 'M↓';
      font-size: 13px;
      font-weight: 700;
      color: var(--at-text-regular);
      line-height: 1;
    }

    button:hover .ql-markdown::before,
    button.ql-active .ql-markdown::before {
      color: var(--at-celadon);
    }

    /* 下拉文案：snow 只为 Normal/Small/Large/Huge 配了 ::before，自定义档位与中文标题都得自己补，
       否则每一项都会落到兜底的 'Normal'。档位值要与脚本里的 SIZE_OPTIONS 一致 */
    @each $size, $label in (14px: '14', 16px: '16', 18px: '18', 20px: '20', 24px: '24', 28px: '28') {
      .ql-picker.ql-size .ql-picker-item[data-value='#{$size}']::before,
      .ql-picker.ql-size .ql-picker-label[data-value='#{$size}']::before {
        content: '#{$label}';
      }
    }

    @each $level, $label in (1: '标题1', 2: '标题2', 3: '标题3', 4: '标题4') {
      .ql-picker.ql-header .ql-picker-item[data-value='#{$level}']::before,
      .ql-picker.ql-header .ql-picker-label[data-value='#{$level}']::before {
        content: '#{$label}';
      }
    }

    /* 未设值时 Quill 不写 data-value（配置里的 `false` 那一项就是这种），size 与 header 的默认都叫正文 */
    .ql-picker.ql-size .ql-picker-item:not([data-value])::before,
    .ql-picker.ql-size .ql-picker-label:not([data-value])::before,
    .ql-picker.ql-header .ql-picker-item:not([data-value])::before,
    .ql-picker.ql-header .ql-picker-label:not([data-value])::before {
      content: '正文';
    }
  }

  :deep(.ql-container) {
    border: none;
    min-height: 350px;
    font-size: 15px;
    background: var(--at-bg-card);
    color: var(--at-text-main);
  }

  /* .ql-editor 是 height:100%，而父级高度只来自上面的 min-height（高度不确定）时百分比会退化成 auto：
     编辑器只占内容高，下面被 min-height 撑出的那截不是编辑器，点上去没有光标（新建文章、短稿时最明显）。
     下限放到编辑器自己身上，内容多了照常长高 */
  :deep(.ql-editor) {
    min-height: 350px;
  }

  /* 表格块在编辑器里给一层虚线轮廓：它是整块只读内容，不是普通段落 */
  :deep(.ql-editor .ql-table-embed) {
    outline: 1px dashed var(--at-border-warm);
    outline-offset: -1px;
  }

  .editor-footer {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 6px 12px;
    border-top: 1px dashed var(--at-border-warm);
    font-size: 12px;
    color: var(--at-text-secondary);

    // 字数靠左，登录时长与图片用量靠右
    .word-count {
      margin-right: auto;
    }
  }

  .body-image-meter {
    &.is-near-limit {
      color: var(--el-color-warning);
    }
  }
}

.version-conflict-actions {
  margin-top: 8px;
}

/* 公式对话框里的实时预览 */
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
    color: #909399;
  }

  .formula-preview-body {
    overflow-x: auto;
    text-align: center;
  }

  .formula-empty {
    font-size: 13px;
    color: #c0c4cc;
  }
}

.cover-upload-wrapper {
  display: flex;
  align-items: flex-end;
  gap: 15px;
}

.cover-preview {
  width: 178px;
  height: 178px;
  position: relative;
  border-radius: 6px;
  overflow: hidden;

  .avatar {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }

  .overlay {
    position: absolute;
    top: 0;
    left: 0;
    width: 100%;
    height: 100%;
    background: rgba(0, 0, 0, 0.5);
    color: #fff;
    display: flex;
    flex-direction: column;
    justify-content: center;
    align-items: center;
    opacity: 0;
    transition: 0.3s;

    .el-icon {
      font-size: 24px;
      margin-bottom: 4px;
    }
  }

  &:hover .overlay {
    opacity: 1;
  }
}

.avatar-uploader-icon {
  font-size: 28px;
  color: #8c939d;
  width: 178px;
  height: 178px;
  border: 1px dashed var(--at-border-warm);
  border-radius: 6px;
  display: flex;
  justify-content: center;
  align-items: center;

  &:hover {
    border-color: var(--at-celadon);
  }
}

.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 15px;
  padding-top: 10px;
}



.table-wrapper {
  position: relative;   /* v-loading 遮罩的定位参照 */
  flex: 1;
  display: flex;
  flex-direction: column;
  margin-top: 10px;
}

.ql-editor {
  padding: 0;
}

:deep(.modern-table) {
  --el-table-bg-color: var(--at-bg-card);
  --el-table-tr-bg-color: var(--at-bg-card);
  --el-table-row-hover-bg-color: var(--at-row-hover);
  --el-table-border-color: var(--at-divider-warm);

  .el-table__header th {
    background-color: var(--at-bg-stat);
    color: var(--at-text-regular);
    font-weight: bold;
    border-bottom: 1px solid var(--at-border-warm);
  }


  .el-table__row {
    height: 90px;
  }
}





.creator-tag {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 12px;
  background: var(--at-bg-stat);
  border-radius: 6px;
  font-size: 13px;
  color: var(--at-text-regular);

  &.is-me {
    background: var(--at-celadon-tag-bg);
    color: var(--at-celadon-dark);
    font-weight: 500;
  }
}

/* 抽屉 teleport 到 body 之后，祖先链上不再有本组件的 scope 标记，
   所以这类样式要挂在「抽屉根节点」上（它同时带 class 与 scope id），否则会静默失效 */
.history-footer {
  display: flex;
  align-items: center;
  gap: 12px;
  justify-content: flex-end;

  .history-hint {
    margin-right: auto;
    font-size: 12px;
    color: var(--at-text-secondary);
  }
}

.history-layout {
  display: flex;
  width: 100%;
  height: 100%;
  min-height: 0;
}

.history-sidebar {
  width: 248px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  border-left: 1px solid var(--at-border-warm);
  background: transparent;
  transition: width 0.24s cubic-bezier(0.22, 1, 0.36, 1);

  &.is-collapsed {
    width: 44px;

    .history-sidebar-header {
      justify-content: center;
      padding: 0;
    }
  }
}

.history-sidebar-header {
  height: 46px;
  padding: 0 10px 0 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid var(--at-divider-warm);
  flex-shrink: 0;
}

.history-sidebar-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--at-text-main);
  white-space: nowrap;
}

.history-count-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 20px;
  height: 18px;
  padding: 0 6px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  background: var(--at-celadon-tag-bg);
  color: var(--at-celadon);
}

.history-collapse-btn {
  color: var(--at-text-secondary);
  padding: 4px;

  &:hover {
    color: var(--at-celadon);
    background: var(--at-bg-tint);
  }
}

.history-collapsed-strip {
  flex: 1;
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding-top: 18px;
  cursor: pointer;
  color: var(--at-text-secondary);
  transition: background-color 0.2s, color 0.2s;

  &:hover {
    background: var(--at-bg-tint);
    color: var(--at-celadon);
  }
}

.history-collapsed-label {
  writing-mode: vertical-rl;
  letter-spacing: 2px;
  font-size: 13px;
  font-weight: 500;
  user-select: none;
}

.history-timeline {
  flex: 1;
  overflow-y: auto;
  padding: 14px 10px 18px 8px;
}

.history-node {
  display: flex;
  align-items: stretch;
  cursor: pointer;

  &:first-child .history-line-top {
    opacity: 0;
  }

  &:last-child .history-line-bottom {
    opacity: 0;
  }

  &:hover .history-card {
    background: var(--at-bg-tint);
    border-color: var(--at-divider-warm);
  }

  &.is-current .history-dot {
    border-color: var(--at-celadon);
  }

  &.is-active {
    .history-dot {
      background: var(--at-celadon);
      border-color: var(--at-celadon);
      box-shadow: 0 0 0 4px var(--at-celadon-tag-bg);
      transform: scale(1.1);
    }

    .history-card {
      background: var(--at-bg-stat);
      border-color: var(--at-celadon);
      box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
    }

    .history-ver-tag {
      color: var(--at-celadon);
    }
  }
}

.history-rail {
  width: 20px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.history-line {
  width: 2px;
  flex: 1;
  background: var(--at-border-warm);
}

.history-line-top {
  flex: 0 0 14px;
}

.history-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  border: 2px solid var(--at-border-warm);
  background: var(--at-bg-card);
  flex-shrink: 0;
  transition: transform 0.2s ease, background-color 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
  z-index: 1;
}

.history-card {
  flex: 1;
  min-width: 0;
  margin: 0 0 10px 6px;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid transparent;
  transition: background-color 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
}

.history-node-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.history-ver-tag {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  font-weight: 700;
  color: var(--at-text-regular);
}

.history-node-title {
  margin-top: 0;
  font-size: 13px;
  font-weight: 500;
  color: var(--at-text-main);
  line-height: 1.4;
  overflow: hidden;
  white-space: nowrap;

  .history-node-head + & {
    margin-top: 5px;
  }

  &.is-scrolling {
    mask-image: linear-gradient(90deg, #000 88%, transparent);
    -webkit-mask-image: linear-gradient(90deg, #000 88%, transparent);

    .history-node-title-text {
      display: inline-block;
      overflow: visible;
      text-overflow: clip;
      will-change: transform;
      animation: history-title-marquee var(--scroll-duration, 3s) ease-in-out infinite alternate;
    }
  }
}

.history-node-title-text {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.history-node-time {
  margin-top: 4px;
  font-size: 11px;
  color: var(--at-text-secondary);
}

@keyframes history-title-marquee {
  0%, 15% {
    transform: translateX(0);
  }
  85%, 100% {
    transform: translateX(calc(-1 * var(--scroll-dist, 0px)));
  }
}

.history-reader {
  flex: 1;
  min-width: 0;
  overflow-y: auto;
  padding-top: 20px;
}

.preview-wrapper {
  width: 100%;
}

.preview-reader {
  width: 100%;
}

@media (max-width: 768px) {
  .history-layout {
    flex-direction: column;
  }

  .history-sidebar {
    width: 100%;
    max-height: 220px;
    border-left: none;
    border-top: 1px solid var(--at-border-warm);

    &.is-collapsed {
      width: 100%;
      max-height: 46px;

      .history-sidebar-header {
        justify-content: space-between;
        padding: 0 12px;
      }
    }
  }

  .history-collapsed-strip {
    display: none;
  }
}

.preview-container {
  padding: 0 40px 40px;
  max-width: 800px;
  margin: 0 auto;

  /* 标题样式 */
  .article-title {
    margin-top: 0;
    font-size: 28px;
    font-weight: 700;
    color: var(--at-text-main);
    line-height: 1.4;
    margin-bottom: 20px;
  }

  /* 元数据栏 */
  .article-meta {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: 20px;

    .meta-item {
      display: inline-flex;
      align-items: center;
      gap: 5px;
      font-size: 13px;
      color: var(--at-text-secondary);
      margin-right: 20px;

      .el-icon {
        font-size: 15px;
      }
    }

    .meta-right {
      display: flex;
      gap: 10px;
    }
  }

  /* 封面图美化 */
  .article-cover {
    width: 250px;
    margin-bottom: 30px;
    border-radius: 8px;
    overflow: hidden;
    box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);

    .el-image {
      width: 100%;
      display: block;
      transition: transform 0.3s;

      &:hover {
        transform: scale(1.02);
      }
    }

    .image-placeholder {
      height: 200px;
      background: var(--at-bg-stat);
      display: flex;
      justify-content: center;
      align-items: center;
      color: var(--at-text-secondary);
    }
  }

  /* 正文样式排版 */
  .article-content {
    font-size: 16px;
    line-height: 1.8;
    color: var(--at-text-main);
    letter-spacing: 0.5px;

    /* 处理 v-html 内部的图片 */
    :deep(img) {
      max-width: 100%;
      height: auto;
      border-radius: 4px;
      display: block;
      margin: 20px auto;
    }

    /* 段落间距 */
    :deep(p) {
      margin-bottom: 1.5em;
    }

    /* 引用块样式 */
    :deep(blockquote) {
      border-left: 4px solid #e2e8f0;
      padding-left: 16px;
      color: #64748b;
      font-style: italic;
      margin: 20px 0;
    }
  }
}

.drawer-footer {
  border-top: 1px solid var(--at-divider-warm);
  padding: 15px 20px;
  text-align: right;
}

</style>

<style lang="scss">
/* append-to-body 后的 el-drawer 外壳不带父组件 scope 属性，需在此限定 .article-drawer 作用域 */
.article-drawer {
  .el-drawer__header {
    margin-bottom: 0;
    padding: 14px 20px;
    border-bottom: 1px solid var(--at-divider-warm);
    color: var(--at-text-main);
    font-weight: bold;
  }

  &.is-history-drawer .el-drawer__body {
    padding: 0;
    overflow: hidden;
    display: flex;
  }
}
</style>