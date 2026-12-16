/** 长度与上传大小上限：与后端 ContentLimits / ReasonLimits / BodyImageLimits 对齐 */
export const USERNAME_MAX_LENGTH = 15
export const PASSWORD_MAX_LENGTH = 72

export const TITLE_MAX_LENGTH = 30
export const CATEGORY_NAME_MAX_LENGTH = 20
export const CATEGORY_ALIAS_MAX_LENGTH = 30

export const NICKNAME_MIN_LENGTH = 2
export const NICKNAME_MAX_LENGTH = 20
export const SIGNATURE_MAX_LENGTH = 60

export const COMMENT_MAX_LENGTH = 200
export const REASON_MAX_LENGTH = 200

export const AVATAR_MAX_SIZE = 2 * 1024 * 1024
export const AVATAR_MAX_SIZE_TEXT = `${AVATAR_MAX_SIZE / 1024 / 1024}MB`
export const COVER_MAX_SIZE = 3 * 1024 * 1024
export const COVER_MAX_SIZE_TEXT = `${COVER_MAX_SIZE / 1024 / 1024}MB`
/** 原图只在浏览器内裁剪，不进服务器，上限比产物宽松 */
export const SOURCE_IMAGE_MAX_SIZE = 10 * 1024 * 1024
export const SOURCE_IMAGE_MAX_SIZE_TEXT = `${SOURCE_IMAGE_MAX_SIZE / 1024 / 1024}MB`
