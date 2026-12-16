import request from "@/utils/request.js";

export function likeArticleService(articleId) {
    return request.put("/article/" + articleId + "/like")
}

export function unlikeArticleService(articleId) {
    return request.delete("/article/" + articleId + "/like")
}

export function favoriteArticleService(articleId) {
    return request.put("/article/" + articleId + "/favorite")
}

export function unfavoriteArticleService(articleId) {
    return request.delete("/article/" + articleId + "/favorite")
}

/** 我的收藏分页（仅已发布文章，按收藏时间倒序）；search 为空不过滤，searchType 0 标题 / 1 作者 */
export function getMyFavoritesService(conditions) {
    return request.get("/user/favorites", {params: conditions})
}
