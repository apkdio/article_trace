import request from "@/utils/request.js";

export function likeArticleService(articleId) {
    return request.put("/reader/like/" + articleId)
}

export function unlikeArticleService(articleId) {
    return request.delete("/reader/like/" + articleId)
}

export function favoriteArticleService(articleId) {
    return request.put("/reader/favorite/" + articleId)
}

export function unfavoriteArticleService(articleId) {
    return request.delete("/reader/favorite/" + articleId)
}

/** 我的收藏分页（仅已发布文章，按收藏时间倒序）；search 为空不过滤，searchType 0 标题 / 1 作者 */
export function getMyFavoritesService(conditions) {
    return request.get("/reader/favorites", {params: conditions})
}
