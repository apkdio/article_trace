/** 用户角色（user.type）：与后端 CurrentUser.ROLE_* 保持一致 */
export const ROLE = Object.freeze({
    MASTER: 0,
    AUTHOR: 1,
    READER: 2
})

export const ROLE_LABELS = Object.freeze({
    [ROLE.MASTER]: '站长',
    [ROLE.AUTHOR]: '作者',
    [ROLE.READER]: '读者'
})

/** 站内公共角色标签的 el-tag 配色（账号管理页另有自己的配色） */
export const ROLE_TAG_TYPES = Object.freeze({
    [ROLE.MASTER]: 'primary',
    [ROLE.AUTHOR]: 'warning',
    [ROLE.READER]: 'info'
})

/** 常用角色集合：路由 meta.roles 与 checkType 统一引用 */
export const ALL_ROLES = Object.freeze([ROLE.MASTER, ROLE.AUTHOR, ROLE.READER])
export const STAFF_ROLES = Object.freeze([ROLE.MASTER, ROLE.AUTHOR])
export const MASTER_ROLES = Object.freeze([ROLE.MASTER])
