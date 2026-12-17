import mainPage from "@/views/user/mainPage.vue"
import loginPage from "@/views/public/login.vue"
import {createRouter, createWebHistory} from "vue-router";
import articleCategory from "@/views/article/ArticleCategory.vue"
import articleList from "@/views/article/ArticleManage.vue"
import UserLogo from "@/views/user/UserLogo.vue"
import userInfo from "@/views/user/UserInfo.vue"
import updateUserPassword from "@/views/user/UserResetPassword.vue"
import home from "@/views/user/home.vue"
import accountManage from '@/views/user/AccountManage.vue'
import avatarReview from '@/views/user/AvatarReview.vue'
import reportManage from '@/views/user/ReportManage.vue'
import reviewCenter from '@/views/user/ReviewCenter.vue'
import publicHome from "@/views/public/publicHome.vue";
import readerHome from "@/views/public/readerHome.vue";
import myFavorites from "@/views/public/MyFavorites.vue";
import authorApply from "@/views/public/AuthorApply.vue";
import articleInfo from "@/views/public/articleInfo.vue";
import {ALL_ROLES, MASTER_ROLES, STAFF_ROLES} from "@/constants/role.js";


const routes = [
    // 顶层必须写 "/"：空串只对嵌套子路由生效，写 "" 匹配不到根路径，会直接掉进兜底 error 页
    {path: "/", redirect: "/publicHome"},
    {path: "/publicHome", component: publicHome, name: "PublicHome", meta: {title: "首页"}},
    {
        path: "/article/:id", component: articleInfo, name: "ArticleInfo", props: true,
        // 标题由页面取到文章后自己写，这里只是加载期间的兜底
        meta: {noTransition: true, title: "文章"}
    },
    {
        path: "/reader/home", component: readerHome, redirect: "/reader/info", name: "ReaderHome",
        meta: {roles: ALL_ROLES}, children: [
            {path: "/reader/info", component: userInfo, name: "ReaderInfo", meta: {title: "个人信息", roles: ALL_ROLES}},
            {
                path: "/reader/favorites",
                component: myFavorites,
                name: "ReaderFavorites",
                meta: {noTransition: true, title: "我的收藏", roles: ALL_ROLES}
            },
            {
                path: "/reader/apply",
                component: authorApply,
                name: "ReaderApply",
                meta: {noTransition: true, title: "申请成为作者", roles: ALL_ROLES}
            },
            {
                path: "/reader/updateLogo",
                component: UserLogo,
                name: "ReaderLogo",
                meta: {noTransition: true, title: "修改头像", roles: ALL_ROLES}
            },
            {
                path: "/reader/updatePassword",
                component: updateUserPassword,
                name: "UpdateReaderPassword",
                meta: {noTransition: true, title: "修改密码", roles: ALL_ROLES}
            }
        ]
    },
    {path: "/login", component: loginPage, name: "Login", meta: {title: "登录"}},
    {
        path: "/mainPage", component: mainPage, redirect: "/home", name: "MainPage",
        meta: {roles: STAFF_ROLES}, children: [
            {path: "/home", component: home, name: "Home", meta: {title: "后台首页", roles: STAFF_ROLES}},
            {
                path: "/article/category",
                component: articleCategory,
                name: "ArticleCategory",
                meta: {noTransition: true, title: "分类管理", roles: STAFF_ROLES}
            },
            {
                path: "/article/list",
                component: articleList,
                name: "ArticleList",
                meta: {noTransition: true, title: "文章管理", roles: STAFF_ROLES}
            },
            {
                path: "/user/info",
                component: userInfo,
                name: "UserInfo",
                meta: {noTransition: true, title: "个人信息", roles: STAFF_ROLES}
            },
            {
                path: "/user/updateLogo",
                component: UserLogo,
                name: "UserLogo",
                meta: {noTransition: true, title: "修改头像", roles: STAFF_ROLES}
            },
            {
                path: "/user/updatePassword",
                component: updateUserPassword,
                name: "UpdateUserPassword",
                meta: {noTransition: true, title: "修改密码", roles: STAFF_ROLES}
            },
            {
                path: "/user/favorites",
                component: myFavorites,
                name: "UserFavorites",
                meta: {noTransition: true, title: "我的收藏", roles: STAFF_ROLES}
            },
            {
                path: "/user/accountManage",
                component: accountManage,
                name: "AccountManage",
                meta: {noTransition: true, title: "账号管理", roles: MASTER_ROLES}
            },
            {
                path: "/avatar/review",
                component: avatarReview,
                name: "AvatarReview",
                meta: {noTransition: true, title: "头像审核", roles: MASTER_ROLES}
            },
            {
                path: "/report/manage",
                component: reportManage,
                name: "ReportManage",
                meta: {noTransition: true, title: "举报处理", roles: MASTER_ROLES}
            },
            {
                path: "/review/center",
                component: reviewCenter,
                name: "ReviewCenter",
                meta: {noTransition: true, title: "审核中心", roles: MASTER_ROLES}
            }
        ],
    },
    // 这条必须给 path：不写 path 时 vue-router 会把它当成 "/"，从而抢走根路径（表现为打开裸地址落到出错页）
    {path: "/error", component: () => import('@/views/error.vue'), name: "ErrorPage", meta: {noTransition: true, title: "出错了"}},
    {
        path: '/:pathMatch(.*)*', name: 'NotFound', component: () => import('@/views/error.vue'),
        meta: {noTransition: true, title: "出错了"}
    }
]
const router = createRouter({
    history: createWebHistory(),
    routes: routes,
})

const DEFAULT_TITLE = '文迹'

/**
 * 路由守卫：只管入口显隐与跳转，不是安全防线——真正的权限判定在后端 TokenCheck
 * （接口默认需要登录，@AllowAnonymous 公开，@RequireRole 限定角色）。
 * meta.roles 只影响前端入口与跳转，和后端接口权限各自维护；未标 roles 的路由视为公开。
 */
router.beforeEach(async (to) => {
    if (!to.meta || !to.meta.roles) return true
    // 动态 import 打破加载环：store → request.js → router（本文件）
    const {userInfoStore} = await import("@/stores/userInfo.js")
    const store = userInfoStore()
    // 进入受保护路由前引导一次会话：刷新角色并恢复「本地缓存缺失但 Cookie 有效」的登录态
    await store.bootstrapSession({maxAge: 30_000})
    if (!store.id) {
        return {name: "Login", query: {redirect: to.fullPath}}
    }
    if (!to.meta.roles.includes(store.type)) {
        return {name: "ErrorPage"}
    }
    return true
})

/**
 * 页面标题统一在这里落：路由给静态标题，页面自己设的（文章标题、站名、登录页的三种状态）
 * 在挂载后覆盖它——afterEach 先于组件渲染。不加站点后缀，按功能页名即可。
 */
router.afterEach((to) => {
    document.title = (to.meta && to.meta.title) || DEFAULT_TITLE
})

export default router
