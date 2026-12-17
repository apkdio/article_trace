import request from "@/utils/request.js";


export function getArticleWithConditions(condition) {
    return request.get("/article/list", {params: condition})
}

/**
 * 组装「文章 + 封面」的 multipart 请求体。
 *
 * 后端用 @RequestPart("article") 接收 JSON 部分，所以这里必须显式声明
 * type 为 application/json —— 否则会被当成普通表单字段解析而报错。
 * cover 为空时只提交文章部分，后端据此判断「不换封面」。
 */
function buildArticleForm(articleData, coverFile) {
    const form = new FormData()
    form.append('article', new Blob([JSON.stringify(articleData)], {type: 'application/json'}))
    if (coverFile) {
        form.append('cover', coverFile)
    }
    return form
}

// 文章保存带正文/封面 multipart，上限 10MB，单独放宽超时
const ARTICLE_SAVE_TIMEOUT = 60000

export function addArticleService(articleData, coverFile) {
    return request.post("/article/add", buildArticleForm(articleData, coverFile), {timeout: ARTICLE_SAVE_TIMEOUT})
}

export function getArticleDetail(id) {
    return request.get("/article/public/" + id)
}

export function updateArticleService(articleData, coverFile) {
    return request.patch("/article/update/" + articleData.id, buildArticleForm(articleData, coverFile), {timeout: ARTICLE_SAVE_TIMEOUT})
}

export function deleteArticleService(id, pass) {
    return request.delete("/article/delete", {params: {articleId: id, masterPass: pass}})
}

export function getArticleWithConditionsMaster(condition) {
    return request.get("/article/manageArticles", {params: condition})
}

/** 版本探针：作者本人或站长可查，编辑抽屉轮询冲突用 */
export function getArticleVersionService(id) {
    return request.get("/article/version/" + id)
}

/** 版本探针（批量，站长）：审核列表轮询冲突用 */
export function getArticleVersionsService(ids) {
    return request.post("/article/versions", ids)
}

/** 进入审核：占住这篇文章（单篇，TTL 10 分钟），返回失败表示已有其他审核介入 */
export function acquireArticleReviewLockService(id) {
    return request.post("/article/review-lock/" + id)
}

/** 离开审核 / 审核完成：释放占用 */
export function releaseArticleReviewLockService(id) {
    return request.delete("/article/review-lock/" + id)
}

/** 时光机：本人文章的已发布版本列表 */
export function getArticleHistoryService(id) {
    return request.get("/article/history/" + id)
}

/** 时光机：取某一版正文（只读） */
export function getArticleHistoryVersionService(id, version) {
    return request.get(`/article/history/${id}/${version}`)
}

/**
 * 审核文章：state=1 通过发布 / 3 驳回（驳回必须带理由，作者会看到）。
 * version 是审阅时那一行的版本号，后端据此拒绝「审的是旧稿」。
 */
export function assessArticleService(id, state, rejectReason, version) {
    return request.patch("/article/assess", null, {
        params: {id: id, state: state, rejectReason: rejectReason, version: version}
    })
}

export function getPublicArticlesService(conditions) {
    return request.get("/article/public/list", {params: conditions})
}

export function getTopArticlesService() {
    return request.get("/article/public/hot")
}

export function getWriterInfoService(nickName) {
    return request.get("/user/writerInfo", {params: {nickName: nickName}})
}
export function getMasterInfoService() {
    return request.get("/user/masterInfo")
}

export function addViewService(articleId) {
    request.patch("/article/public/" + articleId + "/views").catch()
}

export function getCommentsService(conditions) {
    const {articleId, ...params} = conditions
    return request.get(`/article/${articleId}/comments`, {params})
}

export function addCommentService(commentData) {
    return request.post(`/article/${commentData.articleId}/comments`, commentData)
}

export function deleteCommentService(id, articleId) {
    return request.delete(`/article/comments/${id}`, {params: {articleId}})
}