<script setup>
import {ref} from 'vue'
import {userInfoStore} from "@/stores/userInfo.js";
import { updateUserPassService} from "@/api/user.js";
import {Lock} from '@element-plus/icons-vue'
import router from "@/router/index.js";
import {confirmPasswordValid} from "@/utils/validators.js";
import InfoFormShell from "@/components/InfoFormShell.vue";
import {PASSWORD_MAX_LENGTH} from "@/constants/limits.js";
import {notifyApiError} from "@/utils/requestError.js";

const userPassRef = ref()
const errorList = ref({})
const userPass = ref({
  id: null,
  oriPass: '',
  newPass: '',
  confirmPass: '',
})

const confirmPasswordValidator = confirmPasswordValid(() => userPass.value.newPass)

const rules = {
  oriPass: [
    {required: true, message: '请输入原密码', trigger: 'blur'}
  ],
  newPass: [
    {required: true, message: '请输入新密码', trigger: 'blur'},
    {pattern: new RegExp(`^\\S{1,${PASSWORD_MAX_LENGTH}}$`), message: `密码需为 1-${PASSWORD_MAX_LENGTH} 个非空白字符！`, trigger: 'blur'}
  ],
  confirmPass: [
    {required: true, message: '请输入确认密码！'},
    {validator: confirmPasswordValidator}
  ]
}

const updateUserPass = () => {
  if (userPassRef.value) {
    userPassRef.value.validate().then(
        async () => {
          try {
            const result = await updateUserPassService(userPass.value)
            if (result.code === 0) {
              await userInfoStore().clearSessionState()
              ElMessage.success("修改成功！请重新登录！");
              router.push('/login')
            } else if (typeof result.message === 'string') {
              // 纯文本失败（如参数校验）：不能拿去做 `in` 判断，否则 TypeError 会把真实原因吞掉
              ElMessage.error(result.message)
            } else if (result.code === 1 && result.message && 'Redis' in result.message) {
              ElMessage.warning("密码已更改！缓存未删除，请重新登录一次更新缓存！")
            } else if (result.code === 1 && result.message && !("error" in result.message)) {
              errorList.value = result.message
            } else {
              ElMessage.error(result.message?.error || "修改失败！")
            }
          } catch (err) {
            notifyApiError(err, "服务器响应失败！")
          }
        }
    )
  }
}
</script>

<template>
  <InfoFormShell title="修改密码">
    <el-row>
        <el-col :xs="24" :sm="20" :md="16" :lg="12">
          <el-form
              ref="userPassRef"
              :model="userPass"
              :rules="rules"
              label-width="100px"
              label-position="top"
              size="large"
              class="custom-form"
          >
            <el-form-item label="原始密码" prop="oriPass" :error="errorList.oriPass">
              <el-input type="password" show-password v-model="userPass.oriPass" placeholder="输入您的原密码"
                        :prefix-icon="Lock" >
              </el-input>
            </el-form-item>

            <el-form-item label="新密码" prop="newPass" :error="errorList.newPass">
              <el-input
                  type="password"
                  show-password
                  v-model="userPass.newPass"
                  placeholder="输入新密码（最长60位）"
                  :prefix-icon="Lock"
                  show-word-limit
              />
            </el-form-item>

            <el-form-item label="确认密码" prop="confirmPass" :error="errorList.confirmPass">
              <el-input
                  v-model="userPass.confirmPass"
                  type="password"
                  show-password
                  placeholder="再次输入新密码"
                  :prefix-icon="Lock"
              />
            </el-form-item>

            <el-form-item class="action-item">
              <el-button type="primary" class="submit-btn" @click="updateUserPass()">提交修改</el-button>
            </el-form-item>
          </el-form>
        </el-col>
    </el-row>
  </InfoFormShell>
</template>

<style lang="scss" scoped>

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