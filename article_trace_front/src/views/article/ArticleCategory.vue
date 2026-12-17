<script setup>
import {Delete, Edit, Collection, UserFilled, Timer, Plus, Refresh} from '@element-plus/icons-vue'
import {addCategory, deleteCategory, updateCategory} from "@/api/category.js"
import {onMounted, ref, computed} from 'vue'
import {categoryStore} from "@/stores/category.js";
import {userInfoStore} from "@/stores/userInfo.js";
import {checkPersonInfo} from "@/api/checkPersonInfo.js";
import router from "@/router/index.js";
import {confirmCompleteProfile} from "@/utils/confirm.js";
import {errorText} from "@/utils/errorText.js";
import {notifyApiError} from "@/utils/requestError.js";
import PageHeader from "@/components/PageHeader.vue";
import StatCard from "@/components/StatCard.vue";
import {checkType} from "@/api/user.js";
import {ROLE, STAFF_ROLES} from "@/constants/role.js";
import {CATEGORY_ALIAS_MAX_LENGTH, CATEGORY_NAME_MAX_LENGTH} from "@/constants/limits.js";

const categoriesStore = categoryStore()
const categories = computed(() => categoriesStore.list)
const categoryRef = ref()
const isLoading = ref(true)
const showAddCategory = ref(false)
const errorList = ref({})
const state = ref(0)
const categoryData = ref({
  categoryId: null,
  categoryName: "",
  categoryAlias: ""
})

const rules = {
  categoryName: [{required: true, message: '请输入分类名称', trigger: 'blur'},
    {min: 1, max: CATEGORY_NAME_MAX_LENGTH, message: `分类名称长度需在 1 到 ${CATEGORY_NAME_MAX_LENGTH} 个字符`, trigger: 'blur'},
    {pattern: /^\S(.*\S)?$/, message: '首尾不能是空格', trigger: 'blur'}]
}

const myCategoriesCount = computed(() => {
  return categories.value.filter(c => c.createUser === userInfoStore().id).length
})

onMounted(() => {
  if (!checkType(STAFF_ROLES)) {
    router.push({name:"ErrorPage"})
    return
  }
  if (checkPersonInfo()) getCategories()
  else {
    confirmCompleteProfile(router)
  }
})

const loadCategories = async (force = false) => {
  try {
    await categoriesStore.load({force})
  } catch (error) {
    notifyApiError(error, "数据获取失败！")
  } finally {
    isLoading.value = false
  }
}
const getCategories = () => loadCategories()
const refreshCategories = () => loadCategories(true)

function addOrUpdate() {
  categoryRef.value.validate((valid) => {
    if (valid) {
      let resultData = state.value === 1 ? addCategory(categoryData.value) : updateCategory(categoryData.value)
      resultData.then((result) => {
        if (result.code === 0) {
          ElMessage.success("操作成功！")
          showAddCategory.value = false
          clearInfo()
          refreshCategories()
        } else {
          if (typeof result.message === 'string') {
            ElMessage.error(result.message)
          } else {
            errorList.value = result.message || {}
            ElMessage.error("操作失败！")
          }
        }
      }).catch((error) => notifyApiError(error, "系统响应异常"))
    }
  })
}

function editCategory(data) {
  showAddCategory.value = true;
  state.value = 2
  categoryData.value = {
    categoryName: data.categoryName,
    categoryAlias: data.categoryAlias,
    categoryId: data.id
  }
}

function deleteObject(id) {
  ElMessageBox.confirm("确认删除该分类吗？删除后不可恢复。", "警告", {
    confirmButtonText: "确认",
    cancelButtonText: "取消",
    type: "warning",
    buttonSize: "default"
  }).then(async () => {
    try {
      const res = await deleteCategory(id)
      if (res.code === 0) {
        ElMessage.success("删除成功")
        refreshCategories()
      } else {
        ElMessage.error(errorText(res.message, "删除失败！"))
      }
    } catch (err) {
      notifyApiError(err, "删除失败！")
    }
  }).catch(() => {
    ElMessage.info("取消删除！")
  })
}

function clearInfo() {
  errorList.value = {}
  if (categoryRef.value) categoryRef.value.resetFields()
  categoryData.value = {categoryId: null, categoryName: "", categoryAlias: ""}
}

const handleClose = (done) => {
  clearInfo();
  done();
}
</script>

<template>
  <div class="category-manage-main">
    <PageHeader title="文章分类管理">
      <template #actions>
        <el-button :icon="Refresh" circle @click="refreshCategories" title="刷新数据"/>
        <el-button type="primary" :icon="Plus" size="large" @click="showAddCategory=true;state=1">新增分类</el-button>
      </template>
    </PageHeader>


    <div class="category-body" v-loading="isLoading" element-loading-text="正在为您加载文章类型列表...">
        <el-row :gutter="20" class="stat-section" style="margin-bottom: 16px">
          <el-col :span="6">
            <StatCard label="全站分类" :value="categories.length" color="indigo">
              <template #icon><el-icon><Collection/></el-icon></template>
            </StatCard>
          </el-col>
          <el-col :span="6">
            <StatCard label="我创建的" :value="myCategoriesCount" color="green">
              <template #icon><el-icon><UserFilled/></el-icon></template>
            </StatCard>
          </el-col>
        </el-row>

        <div class="table-container">
          <el-table :data="categories" style="width: 100%" class="modern-table">
            <el-table-column label="序号" width="100" type="index" align="center"/>

            <el-table-column label="分类名称 / 描述" width=260>
              <template #default="{ row }">
                <div class="category-info">
                  <span class="category-name">{{ row.categoryName }}</span>
                  <span class="category-alias">{{ row.categoryAlias || '暂无详细描述...' }}</span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="创建者" width="240">
              <template #default="{ row }">
                <div class="creator-tag" :class="{ 'is-me': row.createUser === userInfoStore().id }">
                  <el-icon v-if="row.createUser === userInfoStore().id">
                    <UserFilled/>
                  </el-icon>
                  <span>{{ row.createUserName }}</span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="时间轨迹">
              <template #default="{ row }">
                <div class="time-track">
                  <div class="create-time">
                    <el-icon>
                      <Timer/>
                    </el-icon>
                    <span>{{ row.createTime }}</span>
                  </div>
                  <div class="update-info">
                    更新于: {{ row.updateTime || '暂无修改' }}
                    <span v-if="row.lastUpdateUserName">({{ row.lastUpdateUserName }})</span>
                  </div>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="操作" width="120" fixed="right">
              <template #default="{ row }">
                <div class="action-btns">
                  <el-tooltip content="修改分类信息" placement="top" :enterable="false">
                    <el-button :icon="Edit" circle plain type="primary" @click="editCategory(row)"></el-button>
                  </el-tooltip>
                  <el-tooltip v-if="row.createUser === userInfoStore().id || userInfoStore().type === ROLE.MASTER"
                              content="永久删除" placement="top" :enterable="false">
                    <el-button :icon="Delete" circle plain type="danger" @click="deleteObject(row.id)"></el-button>
                  </el-tooltip>
                </div>
              </template>
            </el-table-column>

            <template #empty>
              <el-empty description="还没有分类，点击右上方新增一个吧" :image-size="120"/>
            </template>
          </el-table>
        </div>
    </div>

    <el-dialog v-model="showAddCategory" :title="state === 1 ? '新增文章分类' : '编辑分类信息'" width="450px"
               class="custom-dialog" :before-close="handleClose">
      <el-form :model="categoryData" :rules="rules" label-position="top" ref="categoryRef">
        <el-form-item label="分类名称" prop="categoryName" :error="errorList.categoryName">
          <el-input v-model="categoryData.categoryName" placeholder="输入名称（如：技术分享、生活随笔）" :maxlength="CATEGORY_NAME_MAX_LENGTH"
                    show-word-limit></el-input>
        </el-form-item>
        <el-form-item label="分类别名 / 描述" prop="categoryAlias" :error="errorList.categoryAlias">
          <el-input v-model="categoryData.categoryAlias" type="textarea" :rows="3"
                    placeholder="输入该分类的详细描述，有助于清晰管理内容" :maxlength="CATEGORY_ALIAS_MAX_LENGTH" show-word-limit></el-input>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="showAddCategory = false;clearInfo()" round>取消返回</el-button>
          <el-button type="primary" @click="addOrUpdate()" round px-4>确认提交</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.category-manage-main {
  display: flex;
  flex-direction: column;
  animation: fadeIn 0.5s ease-out;
}

.category-body {
  position: relative;   /* v-loading 遮罩的定位参照 */
}


/* 表格内部样式保留并美化 */
.category-info {
  display: flex;
  flex-direction: column;

  .category-name {
    font-weight: 600;
    color: var(--at-text-main);
    font-size: 15px;
  }

  .category-alias {
    font-size: 12px;
    color: var(--at-text-secondary);
    margin-top: 2px;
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

.time-track {
  .create-time {
    display: flex;
    align-items: center;
    gap: 4px;
    font-size: 13px;
    color: var(--at-text-regular);
  }

  .update-info {
    font-size: 11px;
    color: var(--at-text-secondary);
    margin-top: 4px;
  }
}

.action-btns {
  display: flex;
  gap: 8px;
}

/* 对齐之前的表格样式 */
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
}

/* 弹窗圆角与样式 */
:deep(.custom-dialog) {
  border-radius: 12px;

  .el-dialog__header {
    margin-right: 0;
    padding-bottom: 10px;
    border-bottom: 1px solid #f2f2f2;
  }

  .el-form-item__label {
    font-weight: 600;
    color: #444;
  }
}


</style>