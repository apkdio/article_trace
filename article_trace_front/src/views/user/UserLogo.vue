<script setup>
import {Upload, Camera, InfoFilled, WarningFilled, Delete} from '@element-plus/icons-vue'
import {computed, onBeforeUnmount, onMounted, ref} from 'vue'
import logo from '@/assets/defaultLogo.jpg'
import {userInfoStore} from "@/stores/userInfo.js";
import {removeUserLogoService, submitUserLogoService} from "@/api/user.js";
import {getMyAvatarApply} from "@/api/avatar.js";
import {errorText} from "@/utils/errorText.js";
import {notifyApiError} from "@/utils/requestError.js";
import {useRequestSeq} from "@/utils/useRequestSeq.js";
import {checkImageFile, CROP_PRESETS, isAllowedImageType} from "@/utils/upload.js";
import {isGifImageFile} from "@/utils/bodyImages.js";
import {AVATAR_MAX_SIZE, AVATAR_MAX_SIZE_TEXT, SOURCE_IMAGE_MAX_SIZE, SOURCE_IMAGE_MAX_SIZE_TEXT} from "@/constants/limits.js";
import {APPLY_STATUS} from "@/constants/applyStatus.js";
import PageHeader from "@/components/PageHeader.vue";
import ImageCropper from "@/components/ImageCropper.vue";
import {ROLE, STAFF_ROLES} from "@/constants/role.js";

const uploadRef = ref()
const fileList = ref([])
const imgSrc = ref()
const imgKey = ref()
const cropperRef = ref()
// 提交的是裁剪产物；动图没有产物（跳过裁剪），提交时回退到原图
const croppedFile = ref(null)
let previewUrl = ''
const submitting = ref(false)
// 我最新一条提交记录；null 表示从未提交过
const myApply = ref(null)

// 待审期间头像不能改，重置也不该把正在审的那张连带清掉
const isPending = computed(() => myApply.value?.status === APPLY_STATUS.PENDING)
const isRejected = computed(() => myApply.value?.status === APPLY_STATUS.REJECTED)

const pendingDescription = computed(() => {
  const time = myApply.value?.createTime ? `提交于 ${myApply.value.createTime}，` : ''
  return `${time}通过后自动生效，审核期间继续使用当前头像。`
})

const rejectedDescription = computed(() =>
    '原因：' + (myApply.value?.rejectReason || '未说明原因')
)

const refreshAfterUserRefresh = () => {
  // 正在选图/裁剪时不能回填旧头像，否则本地预览被覆盖但提交内容还是用户刚选的图
  if (!croppedFile.value && fileList.value.length === 0) loadValue(1000)
  loadMyApply()
}

onMounted(() => {
  loadValue(1000)
  loadMyApply()
  window.addEventListener('auth:user-refreshed', refreshAfterUserRefresh)
})
onBeforeUnmount(() => {
  if (previewUrl) {
    URL.revokeObjectURL(previewUrl)
    previewUrl = ''
  }
  window.removeEventListener('auth:user-refreshed', refreshAfterUserRefresh)
})
const loadValue = async (maxAge = 0) => {
  // 先按后端的最新值回写 store，再取值——store 是持久化的，
  // 只读它会一直显示上次写入的那张；路由引导刚拉过整份用户信息时 mount 阶段可复用
  try {
    await userInfoStore().refreshUserLogo({maxAge})
  } catch {
    // 刷新失败沿用 store 现有头像，不把已成功的提交/重置误报成失败
  }
  if (croppedFile.value || fileList.value.length > 0) return
  imgSrc.value = userInfoStore().userPicSrc
  imgKey.value = userInfoStore().userPic
}

const {next: nextApplySeq, isLatest: isLatestApply} = useRequestSeq()
const loadMyApply = async () => {
  const seq = nextApplySeq()
  try {
    const res = await getMyAvatarApply()
    if (!isLatestApply(seq)) return
    myApply.value = (res.code === 0) ? (res.data || null) : null
  } catch (err) {
    if (!isLatestApply(seq)) return
    // 拿不到状态不该阻断页面，按「无提交记录」处理
    myApply.value = null
  }
}

const removeUserLogo = () => {
  if (imgKey.value === "" && imgSrc.value === "") {
    ElMessage.warning("已经是默认头像了！")
  } else {
    ElMessageBox.confirm("确定要设置为默认头像吗？", "提示", {
      type: "warning",
      confirmButtonText: "确定",
      cancelButtonText: "取消",
    }).then(() => {
      removeUserLogoService().then(async (result) => {
        if (result.code === 0) {
          ElMessage.success("重置成功！")
          uploadRef.value.clearFiles()
          // 重置成功就本地立即回落到默认头像：别把「预览变没变」押在随后的 nowLogo 上——
          // refreshUserLogo 遇到非 0 会静默返回，那样 imgSrc 还是旧值，预览（含浏览器图片缓存）
          // 会一直显示那张已被删掉的旧头像。下面的 loadValue 只为同步 store 与顶栏。
          imgSrc.value = ''
          imgKey.value = ''
          await loadValue()
        } else {
          ElMessage.error("重置失败！")
        }
      }).catch((err) => {
        notifyApiError(err, "服务器响应失败！")
      })
    }).catch(() => {
      ElMessage.info("已取消重置！")
    })
  }
}


function changeSetSrc(file, fileList) {
  // 待审期间不许改：按钮与 el-upload 都已禁用，这里再兜一道（拖拽等路径也能触发 change）
  if (isPending.value) {
    uploadRef.value?.clearFiles()
    ElMessage.warning("头像正在审核中，通过或驳回后才能重新上传")
    return
  }
  if (fileList.length > 0) {
    const currentFile = fileList[fileList.length - 1]
    if (currentFile.raw && isAllowedImageType(currentFile.raw.type)) {
      // 非动图会先裁剪，所以按原图上限校验；动图跳过裁剪，仍按产物上限
      const limit = isGifImageFile(currentFile.raw) ? AVATAR_MAX_SIZE : SOURCE_IMAGE_MAX_SIZE
      if (!checkImageFile(currentFile.raw, limit)) {
        uploadRef.value.clearFiles()
        return
      }
      // 动图经 canvas 会被拍成静态图，跳过裁剪直接用原图
      if (isGifImageFile(currentFile.raw)) {
        ElMessage.info("动图不做裁剪，直接使用原图")
        croppedFile.value = null
        setPreviewUrl(currentFile.raw)
        return
      }
      cropperRef.value?.open(currentFile.raw)
    } else {
      if (currentFile.raw) {
        ElMessage.error("只支持 JPG、PNG、GIF、BMP、WEBP 格式的图片！")
      }
      uploadRef.value.clearFiles()
    }
  }
}

const setPreviewUrl = (file) => {
  if (previewUrl) URL.revokeObjectURL(previewUrl)
  previewUrl = URL.createObjectURL(file)
  imgSrc.value = previewUrl
}

const onCropped = (file) => {
  croppedFile.value = file
  setPreviewUrl(file)
}

const uploadSubmit = async () => {
  // 裁过的用裁剪产物，动图用原图
  const file = croppedFile.value || fileList.value[fileList.value.length - 1]?.raw
  if (!file) {
    ElMessage.warning("请先选择一张图片！")
    return
  }
  submitting.value = true
  try {
    const res = await submitUserLogoService(file)
    if (res.code === 0) {
      // 提交成功 ≠ 头像已换：普通用户要等站长审核通过，所以只提示「已提交」；
      // 站长本人免审核，提交即生效。
      ElMessage.success(userInfoStore().type === ROLE.MASTER ? "头像已更新" : "已提交，等待站长审核")
    } else {
      ElMessage.error(errorText(res.message, "提交失败！"))
    }
  } catch (err) {
    notifyApiError(err, "服务器响应失败！")
  } finally {
    submitting.value = false
    croppedFile.value = null
    uploadRef.value?.clearFiles()
    // 无论成败都恢复成当前生效的头像：刚才显示的是本地预览图
    await loadValue()
    await loadMyApply()
  }
}
</script>

<template>
  <div class="user-avatar-container">
    <PageHeader title="更换头像"/>

    <div class="avatar-content">
      <el-row :gutter="40">
        <el-col :xs="24" :sm="24" :md="12" :lg="10">
          <div class="section-card">
            <h3 class="section-title">上传新头像</h3>
            <div class="upload-section">
              <el-upload
                  ref="uploadRef"
                  v-model:file-list="fileList"
                  class="avatar-uploader"
                  accept="image/*"
                  :show-file-list="false"
                  :auto-upload="false"
                  :disabled="isPending"
                  :on-change="changeSetSrc"
              >
                <div class="preview-box" :class="{'is-pending': isPending}">
                  <img v-if="imgSrc" :src="imgSrc" class="avatar"/>
                  <img v-else :src="logo" class="avatar default-logo"/>
                  <div class="upload-overlay">
                    <el-icon><Camera/></el-icon>
                    <span>更改图片</span>
                  </div>
                  <div v-if="isPending" class="pending-badge">审核中</div>
                </div>
              </el-upload>

              <el-alert
                  v-if="isPending"
                  class="apply-alert"
                  type="info"
                  :closable="false"
                  show-icon
                  title="新头像正在审核中"
                  :description="pendingDescription"
              />
              <el-alert
                  v-else-if="isRejected"
                  class="apply-alert"
                  type="warning"
                  :closable="false"
                  show-icon
                  title="上次提交的头像未通过审核"
                  :description="rejectedDescription"
              />

              <div class="info-text">
                <p><el-icon><InfoFilled/></el-icon> 支持 JPG/PNG/WEBP 等主流格式，选图后按 1:1 裁剪</p>
                <p><el-icon><WarningFilled/></el-icon> 原图不超过 {{ SOURCE_IMAGE_MAX_SIZE_TEXT }}，裁剪后自动压到 {{ AVATAR_MAX_SIZE_TEXT }} 以内</p>
              </div>

              <div class="button-group">
                <el-button type="primary" :icon="Upload" size="large" round
                           :loading="submitting" :disabled="isPending"
                           @click="uploadSubmit" class="main-btn">
                  确认上传
                </el-button>
                <el-button type="danger" :icon="Delete" plain size="large" round
                           :disabled="isPending" @click="removeUserLogo">
                  重置
                </el-button>
              </div>
            </div>
          </div>
        </el-col>

        <el-col :xs="24" :sm="24" :md="12" :lg="14">
          <div class="preview-showcase">
            <h3 class="section-title">应用预览</h3>

            <div class="showcase-grid">
              <div class="mock-card" v-if="STAFF_ROLES.includes(userInfoStore().type)">
                <div class="card-bg"></div>
                <div class="card-body">
                  <el-avatar :size="80" :src="imgSrc || logo" />
                  <div class="user-meta">
                    <span class="nick">{{ userInfoStore().nickname || '未命名用户' }}</span>
                    <span class="role">文迹作者</span>
                  </div>
                </div>
                <p class="card-hint">作者名片展示效果</p>
              </div>

              <div class="size-variants">
                <div class="variant-item">
                  <el-avatar :size="64" :src="imgSrc || logo" />
                  <span>64px 大</span>
                </div>
                <div class="variant-item">
                  <el-avatar :size="40" :src="imgSrc || logo" />
                  <span>40px 中</span>
                </div>
                <div class="variant-item">
                  <el-avatar :size="28" :src="imgSrc || logo" />
                  <span>28px 小</span>
                </div>
              </div>
            </div>

            <div class="tips-box">
              <h4 class="tips-title">选图建议</h4>
              <ul>
                <li>选图后会按 1:1 裁剪，非正方形图片也能用——把主体放在取景框中央即可。</li>
                <li v-if="STAFF_ROLES.includes(userInfoStore().type)">光线充足、背景简单的照片会让你的个人主页更具高级感。</li>
                <li v-if="STAFF_ROLES.includes(userInfoStore().type)">定期更新头像能保持你的创作动态活跃度。</li>
              </ul>
            </div>
          </div>
        </el-col>
      </el-row>
    </div>
  </div>

  <ImageCropper ref="cropperRef" v-bind="CROP_PRESETS.avatar" @confirm="onCropped"/>
</template>

<style lang="scss" scoped>
/* 保持原有 animation 和 page-header 不变 */
.user-avatar-container {
  display: flex;
  flex-direction: column;
  animation: fadeIn 0.5s ease-out;
  /**
   * 不能写 height:100% + overflow:hidden。
   *
   * 外层 UserLayout 的 .router-content 才是滚动容器（overflow:auto），而它只在
   * 自己的内容超出时才滚。height:100% 让本容器恰好撑满，永远不超出；overflow:hidden
   * 又把超出的部分裁掉——两者一夹，内容超出窗口后就无处可滚。
   * 改用 min-height：内容少时仍占满，内容多时随内容长高，把滚动交回 .router-content。
   */
  min-height: 100%;
}


.section-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--at-text-main);
  margin-bottom: 25px;
  position: relative;
  padding-left: 12px;
  &::before {
    content: '';
    position: absolute;
    left: 0;
    top: 50%;
    transform: translateY(-50%);
    width: 4px;
    height: 16px;
    background: var(--at-celadon);
    border-radius: 2px;
  }
}

.upload-section {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 20px;
  padding-left: 20px;
}

/* 头像预览框 */
.avatar-uploader {
  .preview-box {
    width: 220px;
    height: 220px;
    border-radius: 50%;
    border: 2px dashed var(--at-border-warm);
    overflow: hidden;
    position: relative;
    background: var(--at-bg-stat);
    transition: all 0.3s;
    &:hover {
      border-color: var(--at-celadon);
      .upload-overlay { opacity: 1; }
    }
    /* 审核期间不能再改，别给出可点的暗示 */
    &.is-pending {
      cursor: not-allowed;
      border-style: solid;
      border-color: var(--at-celadon);
      .upload-overlay { display: none; }
      &:hover { border-color: var(--at-celadon); }
    }
  }
  .avatar { width: 100%; height: 100%; object-fit: cover; }
  .upload-overlay {
    position: absolute; top: 0; left: 0; width: 100%; height: 100%;
    background: rgba(0, 0, 0, 0.4); color: #fff;
    display: flex; flex-direction: column; justify-content: center; align-items: center;
    opacity: 0; transition: 0.3s; cursor: pointer;
    .el-icon { font-size: 24px; margin-bottom: 4px; }
  }
  .pending-badge {
    position: absolute; left: 0; right: 0; bottom: 0;
    padding: 6px 0; text-align: center;
    background: rgba(43, 122, 120, 0.92); color: #fff;
    font-size: 13px; letter-spacing: 1px;
  }
}

.apply-alert {
  max-width: 460px;
}

/* 右侧预览区展示 */
.showcase-grid {
  display: flex;
  gap: 30px;
  flex-wrap: wrap;
  margin-bottom: 30px;
}

.mock-card {
  width: 240px;
  background: var(--at-bg-card);
  border-radius: 12px;
  border: 1px solid var(--at-border-warm);
  overflow: hidden;
  box-shadow: var(--at-shadow-card);
  .card-bg { height: 60px; background: var(--at-banner-master); }
  .card-body {
    padding: 0 15px 15px;
    text-align: center;
    margin-top: -40px;
    .user-meta {
      margin-top: 10px;
      display: flex; flex-direction: column;
      .nick { font-weight: bold; color: var(--at-text-main); }
      .role { font-size: 12px; color: var(--at-text-secondary); margin-top: 4px; }
    }
  }
  .card-hint { font-size: 11px; color: var(--at-text-secondary); text-align: center; margin-bottom: 10px; }
}

.size-variants {
  display: flex;
  flex-direction: column;
  justify-content: space-around;
  gap: 15px;
  .variant-item {
    display: flex; align-items: center; gap: 12px;
    span { font-size: 13px; color: var(--at-text-regular); }
  }
}

.tips-box {
  background: var(--at-bg-stat);
  border: 1px solid var(--at-border-warm);
  border-radius: 12px;
  padding: 20px;
  max-width: 500px;
  .tips-title { margin: 0 0 10px; color: var(--at-celadon-dark); font-size: 14px; }
  ul {
    margin: 0; padding-left: 18px;
    li { font-size: 13px; color: var(--at-text-regular); margin-bottom: 6px; line-height: 1.6; }
  }
}

.button-group {
  margin-top: 10px; display: flex; gap: 15px;
  .main-btn { padding-left: 40px; padding-right: 40px; width: 110px}
}

.info-text p {
  display: flex; align-items: center; gap: 6px;
  font-size: 13px; color: var(--at-text-secondary); margin: 4px 0;
}



</style>