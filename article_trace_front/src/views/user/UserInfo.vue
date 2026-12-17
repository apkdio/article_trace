<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { userInfoStore } from "@/stores/userInfo.js";
import { updateUserInfoService } from "@/api/user.js";
import { errorText } from "@/utils/errorText.js";
import { notifyApiError } from "@/utils/requestError.js";
import { User, Postcard, Message } from '@element-plus/icons-vue'
import InfoFormShell from "@/components/InfoFormShell.vue";
import {ROLE} from "@/constants/role.js";
import {NICKNAME_MAX_LENGTH, NICKNAME_MIN_LENGTH, SIGNATURE_MAX_LENGTH} from "@/constants/limits.js";

const userInfoRef = ref()
const errorList = ref({})
// 资料待审时保留用户输入，不用服务端尚未生效的旧值回填
const pendingNotice = ref('')
let submittedProfile = null
let syncedEmail = ''
let syncedProfile = {nickname: '', signature: ''}
const userInfo = ref({
  id: null,
  username: '',
  nickname: '',
  email: '',
  // 个签只开放给作者与站长（type: 0 站长 / 1 作者 / 2 读者）
  type: 2,
  signature: '',
})

const rules = {
  nickname: [
    { required: true, message: '请输入用户昵称', trigger: 'blur' },
    {
      pattern: /^\S(.*\S)?$/,
      message: '昵称首尾不能是空格',
      trigger: 'blur'
    },
    {
      min: NICKNAME_MIN_LENGTH,
      max: NICKNAME_MAX_LENGTH,
      message: `昵称长度需为 ${NICKNAME_MIN_LENGTH}-${NICKNAME_MAX_LENGTH} 个字符`,
      trigger: 'blur'
    }
  ],
  email: [
    { required: true, message: '请输入用户邮箱', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' }
  ],
  signature:[
    {max: SIGNATURE_MAX_LENGTH, message: `个性签名长度不能超过${SIGNATURE_MAX_LENGTH}个字符!`}
  ]
}

const syncFromStore = () => {
  const store = userInfoStore()
  const form = userInfo.value
  if (form.email === syncedEmail) form.email = store.email
  syncedEmail = store.email
  form.type = store.type
  if (form.nickname === syncedProfile.nickname) form.nickname = store.nickname
  if ((form.signature ?? '') === syncedProfile.signature) form.signature = store.signature ?? ''
  syncedProfile = {nickname: store.nickname, signature: store.signature ?? ''}
  if (pendingNotice.value && submittedProfile
      && store.nickname === submittedProfile.nickname
      && (store.signature ?? '') === submittedProfile.signature) {
    pendingNotice.value = ''
    submittedProfile = null
    form.nickname = store.nickname
    form.signature = store.signature ?? ''
  }
}

onMounted(() => {
  setDefaultValue()
  window.addEventListener('auth:user-refreshed', syncFromStore)
})
onBeforeUnmount(() => {
  window.removeEventListener('auth:user-refreshed', syncFromStore)
})

const resetForm = () => {
  pendingNotice.value = ''
  submittedProfile = null
  errorList.value = {}
  setDefaultValue()
}

const setDefaultValue = () => {
  // 建议只解构需要的属性，避免把 store 的方法也带入
  const store = userInfoStore();
  userInfo.value = {
    id: store.id,
    username: store.username,
    nickname: store.nickname,
    email: store.email,
    // signature 不回填就会出现「改个签时不自动填充」；type 不回填则个签表单项的
    // v-if(type !== 2) 恒为真，读者也会看到这个框（后端会丢弃读者的签名）
    type: store.type,
    signature: store.signature ?? ''
  }
  syncedEmail = store.email
  syncedProfile = {nickname: store.nickname, signature: store.signature ?? ''}
}

const freshUserInfo = async () => {
  await userInfoStore().fetchUserInfo()
  setDefaultValue()
}

const updateUserInfo = () => {
  errorList.value = {}
  if (userInfoRef.value) {
    userInfoRef.value.validate().then(async () => {
      try {
        const result = await updateUserInfoService(userInfo.value)
        if (result.code === 0) {
          if (result.data?.status === 'PENDING') {
            // 待审不是失败：提示语由后端给，用 info 而不是报错红字；表单保留用户刚填的内容
            pendingNotice.value = result.data.message || '修改已提交，等待站长审核'
            submittedProfile = {
              nickname: userInfo.value.nickname,
              signature: userInfo.value.signature ?? ''
            }
            ElMessage.info(pendingNotice.value)
            // 邮箱等字段后端已生效：静默刷新 store，让顶栏/首页拿到新值，但不覆盖表单
            userInfoStore().refreshUserInfo({force: true}).catch(() => {})
          } else {
            pendingNotice.value = ''
            submittedProfile = null
            ElMessage.success("修改成功！")
            await freshUserInfo()
          }
        }
        else if (result.code === 1 && result.message && typeof result.message === 'object'
            && ('nickname' in result.message || 'signature' in result.message)) {
          errorList.value = result.message
        }
        else {
          ElMessage.error(errorText(result.message, "修改失败！"))
        }
      } catch (err) {
        notifyApiError(err, "服务器响应失败！")
      }
    })
  }
}
</script>

<template>
  <InfoFormShell title="基本资料">
    <el-alert v-if="pendingNotice" class="pending-notice" type="info" :closable="false" show-icon
              :title="pendingNotice"/>
    <el-row>
        <el-col :xs="24" :sm="20" :md="16" :lg="12">
          <el-form
              ref="userInfoRef"
              :model="userInfo"
              :rules="rules"
              label-width="100px"
              label-position="top"
              size="large"
              class="custom-form"
          >
            <el-form-item label="登录名称">
              <el-input v-model="userInfo.username" disabled :prefix-icon="User">
                <template #append>不可修改</template>
              </el-input>
            </el-form-item>

            <el-form-item label="用户昵称" prop="nickname" :error="errorList.nickname">
              <el-input
                  v-model="userInfo.nickname"
                  placeholder="设置一个响亮的昵称吧"
                  :prefix-icon="Postcard"
                  :maxlength="NICKNAME_MAX_LENGTH"
                  show-word-limit
              />
            </el-form-item>

            <el-form-item label="用户邮箱" prop="email">
              <el-input
                  v-model="userInfo.email"
                  placeholder="请输入邮箱地址"
                  :prefix-icon="Message"
              />
            </el-form-item>

            <el-form-item label="个性签名" prop="signature" :error="errorList.signature"
                          v-if="userInfo.type !== ROLE.READER">
              <el-input
                  v-model="userInfo.signature"
                  type="textarea"
                  :rows="2"
                  :placeholder="`一句自我介绍一下（可选，最长 ${SIGNATURE_MAX_LENGTH} 字）`"
                  :maxlength="SIGNATURE_MAX_LENGTH"
                  show-word-limit
              />
            </el-form-item>

            <el-form-item class="action-item">
              <el-button type="primary" class="submit-btn" @click="updateUserInfo">提交修改</el-button>
              <el-button @click="resetForm">重置表单</el-button>
            </el-form-item>
          </el-form>
        </el-col>
    </el-row>
  </InfoFormShell>
</template>

<style lang="scss" scoped>
.pending-notice {
  margin-bottom: 16px;
}

.custom-form {
  /* 调整 Form Item 之间的间距 */
  :deep(.el-form-item) {
    margin-bottom: 25px;
  }

  /* 标签加粗，提升可读性 */
  :deep(.el-form-item__label) {
    font-weight: 600;
    color: var(--at-text-main);
    padding-bottom: 8px !important;
  }

  /* 输入框聚焦效果优化 */
  :deep(.el-input__wrapper) {
    transition: all 0.3s;
    box-shadow: 0 0 0 1px var(--at-border-warm) inset;

    &.is-focus {
      box-shadow: 0 0 0 1px var(--el-color-primary) inset !important;
    }
  }
}

.action-item {
  margin-top: 40px;

  .submit-btn {
    padding: 12px 30px;
    font-weight: 600;
    letter-spacing: 1px;
  }
}

/* 动画定义 */



</style>