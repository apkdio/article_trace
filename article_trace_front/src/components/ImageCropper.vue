<script setup>
import {computed, nextTick, reactive, ref} from 'vue'
import {blobToImageFile} from '@/utils/upload.js'

/**
 * 图片裁剪对话框：
 * - 固定比例模式（头像 1:1 / 封面 3:2）：固定取景框，拖拽选位置、滚轮或滑块缩放，确定后 emit('confirm')；
 * - 自由裁剪模式（正文插图）：整张图铺在画布上，拖动/缩放裁剪框，openFree() 返回 Promise<{action, file?}>。
 *
 * 导出的是带扩展名的 File（后端按扩展名决定对象名），格式固定 JPEG——头像、封面与正文插图都不需要透明通道。
 */
const props = defineProps({
  title: {type: String, default: '裁剪图片'},
  ratioLabel: {type: String, default: ''},
  aspect: {type: Number, default: 1},
  outputWidth: {type: Number, default: 512},
  fileName: {type: String, default: 'crop.jpg'}
})
const emit = defineEmits(['confirm'])

const FRAME_W = 300
const MAX_ZOOM = 4
const FREE_MAX_W = 440
const FREE_MAX_H = 360
const FREE_MIN = 28
const FREE_HANDLES = ['nw', 'n', 'ne', 'e', 'se', 's', 'sw', 'w']

const visible = ref(false)
const dialogMode = ref('fixed')
const freeTitle = ref('')
const freeCanSkipAll = ref(false)
const freeMaxEdge = ref(1600)
const canvasRef = ref()
const freeStageRef = ref()
const freeCanvasRef = ref()
const busy = ref(false)
const zoom = ref(1)
const offset = reactive({x: 0, y: 0})
const freeDisplay = reactive({w: 0, h: 0})
const freeRect = reactive({x: 0, y: 0, w: 0, h: 0})
const frameH = computed(() => Math.round(FRAME_W / props.aspect))
const dialogTitle = computed(() => dialogMode.value === 'free' ? (freeTitle.value || '裁剪正文图片') : props.title)
const dialogWidth = computed(() => dialogMode.value === 'free' ? '520px' : '400px')
const freeBoxStyle = computed(() => ({
  left: `${freeRect.x}px`,
  top: `${freeRect.y}px`,
  width: `${freeRect.w}px`,
  height: `${freeRect.h}px`
}))

let bitmap = null
let bitmapW = 0
let bitmapH = 0
// 恰好铺满取景框的缩放比例（等比 cover），缩放从它算起
let minScale = 1
let fallbackUrl = ''
let dragging = false
let lastX = 0
let lastY = 0
let freeDrag = null
let freeResolve = null
let pendingFreeResult = null
let dialogSession = 0
let closedSession = -1
let closeTimer = null

defineExpose({open, openFree})

// ---------- 固定比例模式 ----------

async function open(file) {
  dialogSession += 1
  dialogMode.value = 'fixed'
  busy.value = true
  try {
    const loaded = await loadBitmap(file)
    bitmap = loaded.bitmap
    fallbackUrl = loaded.fallbackUrl
    bitmapW = bitmap.width
    bitmapH = bitmap.height
    minScale = Math.max(FRAME_W / bitmapW, frameH.value / bitmapH)
    zoom.value = 1
    offset.x = 0
    offset.y = 0
    visible.value = true
    await nextTick()
    draw()
  } catch (e) {
    ElMessage.error('这张图片读不出来，换一张试试（HEIC 等格式浏览器不支持）')
  } finally {
    busy.value = false
  }
}

/** 优先 createImageBitmap：它按 EXIF 方向烘焙，竖拍照片不会躺倒；不支持时退回 img */
async function loadBitmap(file) {
  if (window.createImageBitmap) {
    try {
      return {bitmap: await createImageBitmap(file, {imageOrientation: 'from-image'}), fallbackUrl: ''}
    } catch (e) {
      // 少数格式 createImageBitmap 解不了，落到下面的 img
    }
  }
  const url = URL.createObjectURL(file)
  const img = await new Promise((resolve, reject) => {
    const el = new Image()
    el.onload = () => resolve(el)
    el.onerror = () => reject(new Error('decode failed'))
    el.src = url
  })
  return {bitmap: img, fallbackUrl: url}
}

function draw() {
  const canvas = canvasRef.value
  if (!canvas || !bitmap) return
  const dpr = window.devicePixelRatio || 1
  const w = FRAME_W
  const h = frameH.value
  if (canvas.width !== Math.round(w * dpr)) {
    canvas.width = Math.round(w * dpr)
    canvas.height = Math.round(h * dpr)
  }
  const ctx = canvas.getContext('2d')
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  ctx.clearRect(0, 0, w, h)
  const scale = minScale * zoom.value
  const dw = bitmapW * scale
  const dh = bitmapH * scale
  ctx.drawImage(bitmap, w / 2 + offset.x - dw / 2, h / 2 + offset.y - dh / 2, dw, dh)
}

/** 图片任何时候都要盖满取景框，所以位移不能超过「多出来的那一半」 */
function clampOffset() {
  const scale = minScale * zoom.value
  const maxX = Math.max(0, (bitmapW * scale - FRAME_W) / 2)
  const maxY = Math.max(0, (bitmapH * scale - frameH.value) / 2)
  offset.x = Math.min(maxX, Math.max(-maxX, offset.x))
  offset.y = Math.min(maxY, Math.max(-maxY, offset.y))
}

function setZoom(value) {
  zoom.value = Math.min(MAX_ZOOM, Math.max(1, value))
  clampOffset()
  draw()
}

function onWheel(event) {
  setZoom(zoom.value - Math.sign(event.deltaY) * 0.1)
}

function onPointerDown(event) {
  dragging = true
  lastX = event.clientX
  lastY = event.clientY
  event.currentTarget?.setPointerCapture?.(event.pointerId)
}

function onPointerMove(event) {
  if (!dragging) return
  offset.x += event.clientX - lastX
  offset.y += event.clientY - lastY
  lastX = event.clientX
  lastY = event.clientY
  clampOffset()
  draw()
}

function onPointerUp(event) {
  dragging = false
  event.currentTarget?.releasePointerCapture?.(event.pointerId)
}

async function confirm() {
  if (!bitmap) return
  busy.value = true
  try {
    const scale = minScale * zoom.value
    // 取景框对应的原图区域（原图像素）
    const sw = FRAME_W / scale
    const sh = frameH.value / scale
    const sx = -(FRAME_W / 2 + offset.x - (bitmapW * scale) / 2) / scale
    const sy = -(frameH.value / 2 + offset.y - (bitmapH * scale) / 2) / scale
    // 不放大超出原图：原图比目标小就按原尺寸导出
    const outW = Math.max(1, Math.min(props.outputWidth, Math.round(sw)))
    const outH = Math.max(1, Math.round(outW / props.aspect))
    const out = document.createElement('canvas')
    out.width = outW
    out.height = outH
    const ctx = out.getContext('2d')
    // JPEG 不带透明通道，透明区域会变黑，先铺白底
    ctx.fillStyle = '#ffffff'
    ctx.fillRect(0, 0, outW, outH)
    ctx.drawImage(bitmap, sx, sy, sw, sh, 0, 0, outW, outH)
    const blob = await new Promise((resolve) => out.toBlob(resolve, 'image/jpeg', 0.9))
    if (!blob) throw new Error('toBlob failed')
    emit('confirm', blobToImageFile(blob, props.fileName))
    visible.value = false
  } catch (e) {
    ElMessage.error('裁剪失败，换一张图片试试')
  } finally {
    busy.value = false
  }
}

// ---------- 自由裁剪模式（正文插图） ----------

/** 打开自由裁剪框；队列逐张调用，Promise 在对话框完全关闭后 resolve，避免下一张抢在关闭动画前打开 */
function openFree(file, options = {}) {
  if (freeResolve) {
    const previous = freeResolve
    freeResolve = null
    previous({action: 'cancel'})
  }
  dialogSession += 1
  clearTimeout(closeTimer)
  closeTimer = null
  dialogMode.value = 'free'
  freeTitle.value = options.title || '裁剪正文图片'
  freeCanSkipAll.value = Boolean(options.canSkipAll)
  freeMaxEdge.value = options.maxEdge || 1600
  pendingFreeResult = null
  return new Promise((resolve) => {
    freeResolve = resolve
    loadFreeFile(file)
  })
}

async function loadFreeFile(file) {
  busy.value = true
  try {
    const loaded = await loadBitmap(file)
    bitmap = loaded.bitmap
    fallbackUrl = loaded.fallbackUrl
    bitmapW = bitmap.width
    bitmapH = bitmap.height
    layoutFree()
    visible.value = true
    await nextTick()
    drawFree()
  } catch (e) {
    cleanupBitmap()
    ElMessage.error('这张图片读不出来，换一张试试（HEIC 等格式浏览器不支持）')
    const pending = freeResolve
    freeResolve = null
    dialogMode.value = 'fixed'
    pending?.({action: 'error'})
  } finally {
    busy.value = false
  }
}

function layoutFree() {
  const scale = Math.min(FREE_MAX_W / bitmapW, FREE_MAX_H / bitmapH)
  freeDisplay.w = Math.max(1, Math.round(bitmapW * scale))
  freeDisplay.h = Math.max(1, Math.round(bitmapH * scale))
  resetFreeRect()
}

function drawFree() {
  const canvas = freeCanvasRef.value
  if (!canvas || !bitmap) return
  const dpr = window.devicePixelRatio || 1
  const w = freeDisplay.w
  const h = freeDisplay.h
  canvas.width = Math.round(w * dpr)
  canvas.height = Math.round(h * dpr)
  const ctx = canvas.getContext('2d')
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  ctx.clearRect(0, 0, w, h)
  ctx.drawImage(bitmap, 0, 0, w, h)
}

function resetFreeRect() {
  freeRect.x = 0
  freeRect.y = 0
  freeRect.w = freeDisplay.w
  freeRect.h = freeDisplay.h
}

const clampValue = (value, min, max) => Math.min(max, Math.max(min, value))

function onFreePointerDown(event) {
  if (event.button != null && event.button !== 0) return
  const handle = event.target?.dataset?.handle
  if (!handle) return
  event.preventDefault()
  event.stopPropagation()
  freeDrag = {
    handle,
    startX: event.clientX,
    startY: event.clientY,
    rect: {...freeRect}
  }
  freeStageRef.value?.setPointerCapture?.(event.pointerId)
}

function onFreePointerMove(event) {
  if (!freeDrag) return
  event.preventDefault()
  const dx = event.clientX - freeDrag.startX
  const dy = event.clientY - freeDrag.startY
  const start = freeDrag.rect
  const minW = Math.min(FREE_MIN, freeDisplay.w)
  const minH = Math.min(FREE_MIN, freeDisplay.h)
  if (freeDrag.handle === 'move') {
    freeRect.x = clampValue(start.x + dx, 0, Math.max(0, freeDisplay.w - start.w))
    freeRect.y = clampValue(start.y + dy, 0, Math.max(0, freeDisplay.h - start.h))
    return
  }
  let left = start.x
  let top = start.y
  let right = start.x + start.w
  let bottom = start.y + start.h
  if (freeDrag.handle.includes('w')) left = clampValue(start.x + dx, 0, right - minW)
  if (freeDrag.handle.includes('e')) right = clampValue(right + dx, left + minW, freeDisplay.w)
  if (freeDrag.handle.includes('n')) top = clampValue(start.y + dy, 0, bottom - minH)
  if (freeDrag.handle.includes('s')) bottom = clampValue(bottom + dy, top + minH, freeDisplay.h)
  freeRect.x = left
  freeRect.y = top
  freeRect.w = right - left
  freeRect.h = bottom - top
}

function onFreePointerUp(event) {
  if (!freeDrag) return
  freeDrag = null
  freeStageRef.value?.releasePointerCapture?.(event.pointerId)
}

function finishFree(result) {
  pendingFreeResult = result
  visible.value = false
  // 关闭动画偶发不触发 transitionend 时兜底，避免队列一直等下一张
  clearTimeout(closeTimer)
  closeTimer = setTimeout(() => resolveFreeOnClose(dialogSession), 350)
}

function resolveFreeOnClose(session) {
  if (session !== dialogSession) return
  const pending = freeResolve
  if (!pending) return
  const result = pendingFreeResult || {action: 'cancel'}
  pendingFreeResult = null
  freeResolve = null
  clearTimeout(closeTimer)
  closeTimer = null
  cleanupBitmap()
  if (!visible.value) dialogMode.value = 'fixed'
  pending(result)
}

function onFreeCancel() {
  finishFree({action: 'cancel'})
}

function onFreeSkip() {
  finishFree({action: 'skip'})
}

function onFreeSkipAll() {
  finishFree({action: 'skipAll'})
}

async function confirmFree() {
  if (!bitmap) return
  busy.value = true
  try {
    const scaleX = bitmapW / freeDisplay.w
    const scaleY = bitmapH / freeDisplay.h
    const sx = freeRect.x * scaleX
    const sy = freeRect.y * scaleY
    const sw = freeRect.w * scaleX
    const sh = freeRect.h * scaleY
    const outScale = Math.min(1, freeMaxEdge.value / Math.max(sw, sh))
    const outW = Math.max(1, Math.round(sw * outScale))
    const outH = Math.max(1, Math.round(sh * outScale))
    const out = document.createElement('canvas')
    out.width = outW
    out.height = outH
    const ctx = out.getContext('2d')
    ctx.fillStyle = '#ffffff'
    ctx.fillRect(0, 0, outW, outH)
    ctx.drawImage(bitmap, sx, sy, sw, sh, 0, 0, outW, outH)
    const blob = await new Promise((resolve) => out.toBlob(resolve, 'image/jpeg', 0.9))
    if (!blob) throw new Error('toBlob failed')
    finishFree({action: 'confirm', file: blobToImageFile(blob, 'body.jpg')})
  } catch (e) {
    ElMessage.error('裁剪失败，换一张图片试试')
  } finally {
    busy.value = false
  }
}

function cleanupBitmap() {
  bitmap = null
  freeDrag = null
  if (fallbackUrl) {
    URL.revokeObjectURL(fallbackUrl)
    fallbackUrl = ''
  }
}

function onDialogClose() {
  closedSession = dialogSession
  if (freeResolve) {
    clearTimeout(closeTimer)
    const session = dialogSession
    closeTimer = setTimeout(() => resolveFreeOnClose(session), 350)
  }
}

function onClosed() {
  // 队列下一张可能已经在关闭动画期间打开，旧会话的 closed 不能清掉新图片
  if (closedSession !== dialogSession) return
  if (freeResolve) {
    resolveFreeOnClose(dialogSession)
  } else {
    cleanupBitmap()
    if (!visible.value) dialogMode.value = 'fixed'
  }
}
</script>

<template>
  <el-dialog
      v-model="visible"
      :title="dialogTitle"
      :width="dialogWidth"
      append-to-body
      :close-on-click-modal="false"
      @close="onDialogClose"
      @closed="onClosed"
  >
    <template v-if="dialogMode === 'free'">
      <div class="free-stage-wrap">
        <div
            ref="freeStageRef"
            class="free-stage"
            :style="{width: freeDisplay.w + 'px', height: freeDisplay.h + 'px'}"
            @pointerdown="onFreePointerDown"
            @pointermove="onFreePointerMove"
            @pointerup="onFreePointerUp"
            @pointercancel="onFreePointerUp"
        >
          <canvas
              ref="freeCanvasRef"
              class="free-canvas"
              :style="{width: freeDisplay.w + 'px', height: freeDisplay.h + 'px'}"
          />
          <div class="free-crop-box" :style="freeBoxStyle" data-handle="move">
            <span
                v-for="handle in FREE_HANDLES"
                :key="handle"
                :class="['free-handle', 'is-' + handle]"
                :data-handle="handle"
            />
          </div>
        </div>
      </div>
      <p class="crop-hint">
        <span>拖动裁剪框选区域，拖四角或边调整大小</span>
        <el-button link type="primary" size="small" class="crop-reset" @click="resetFreeRect">重置选区</el-button>
      </p>
    </template>

    <template v-else>
      <div class="crop-stage" :style="{height: frameH + 'px'}">
        <canvas
            ref="canvasRef"
            class="crop-canvas"
            :style="{width: FRAME_W + 'px', height: frameH + 'px'}"
            @pointerdown="onPointerDown"
            @pointermove="onPointerMove"
            @pointerup="onPointerUp"
            @pointercancel="onPointerUp"
            @wheel.prevent="onWheel"
        />
        <div class="crop-grid"></div>
      </div>
      <div class="crop-zoom">
        <span class="crop-zoom-label">缩放</span>
        <el-slider :model-value="zoom" :min="1" :max="MAX_ZOOM" :step="0.01" @input="setZoom"/>
      </div>
      <p class="crop-hint">
        <span v-if="ratioLabel">{{ ratioLabel }} ·</span> 拖动图片选位置，滚轮或滑块缩放
      </p>
    </template>

    <template #footer>
      <template v-if="dialogMode === 'free'">
        <el-button @click="onFreeCancel">取消</el-button>
        <el-button v-if="freeCanSkipAll" @click="onFreeSkipAll">全部跳过</el-button>
        <el-button @click="onFreeSkip">使用原图</el-button>
        <el-button type="primary" :loading="busy" @click="confirmFree">确定裁剪</el-button>
      </template>
      <template v-else>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="busy" @click="confirm">确定</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style lang="scss" scoped>
.crop-stage {
  position: relative;
  display: flex;
  justify-content: center;
  overflow: hidden;
  background: #1f2937;
  border-radius: 6px;
}

.crop-canvas {
  display: block;
  cursor: move;
  touch-action: none;
}

/* 三分线，纯粹为了取景时看着有参照 */
.crop-grid {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background-image: linear-gradient(to right, rgba(255, 255, 255, .35) 1px, transparent 1px),
  linear-gradient(to bottom, rgba(255, 255, 255, .35) 1px, transparent 1px);
  background-size: 33.33% 33.33%;
}

.free-stage-wrap {
  display: flex;
  justify-content: center;
  padding: 2px 0 4px;
}

.free-stage {
  position: relative;
  overflow: hidden;
  border-radius: 6px;
  background: #1f2937;
  touch-action: none;
  user-select: none;
}

.free-canvas {
  display: block;
}

.free-crop-box {
  position: absolute;
  box-sizing: border-box;
  border: 2px solid #fff;
  box-shadow: 0 0 0 9999px rgba(0, 0, 0, .55);
  background-image: linear-gradient(to right, rgba(255, 255, 255, .35) 1px, transparent 1px),
  linear-gradient(to bottom, rgba(255, 255, 255, .35) 1px, transparent 1px);
  background-size: 33.33% 33.33%;
  cursor: move;
  touch-action: none;
}

.free-handle {
  position: absolute;
  width: 12px;
  height: 12px;
  border: 2px solid #fff;
  border-radius: 2px;
  background: var(--at-celadon, #2b7a78);
  box-sizing: border-box;

  &[data-handle="nw"] {
    left: 0;
    top: 0;
    cursor: nwse-resize;
  }

  &[data-handle="n"] {
    left: 50%;
    top: 0;
    transform: translateX(-50%);
    cursor: ns-resize;
  }

  &[data-handle="ne"] {
    right: 0;
    top: 0;
    cursor: nesw-resize;
  }

  &[data-handle="e"] {
    right: 0;
    top: 50%;
    transform: translateY(-50%);
    cursor: ew-resize;
  }

  &[data-handle="se"] {
    right: 0;
    bottom: 0;
    cursor: nwse-resize;
  }

  &[data-handle="s"] {
    left: 50%;
    bottom: 0;
    transform: translateX(-50%);
    cursor: ns-resize;
  }

  &[data-handle="sw"] {
    left: 0;
    bottom: 0;
    cursor: nesw-resize;
  }

  &[data-handle="w"] {
    left: 0;
    top: 50%;
    transform: translateY(-50%);
    cursor: ew-resize;
  }
}

.crop-zoom {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 16px;

  .crop-zoom-label {
    font-size: 13px;
    color: #606266;
    flex-shrink: 0;
  }

  :deep(.el-slider) {
    flex: 1;
  }
}

.crop-hint {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 8px;
  margin: 4px 0 0;
  font-size: 12px;
  color: #909399;
}

.crop-reset {
  height: auto;
  padding: 0;
  font-size: 12px;
}
</style>
