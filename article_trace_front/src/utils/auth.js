import {ElMessage} from 'element-plus';
import router from '@/router/index.js';
import {userInfoStore} from '@/stores/userInfo.js';
import {logoutService} from '@/api/user.js';
import {STAFF_ROLES} from '@/constants/role.js';

/** 按当前角色进入对应的个人中心 */
export function goPersonalCenter() {
    router.push({name: STAFF_ROLES.includes(userInfoStore().type) ? 'MainPage' : 'ReaderHome'});
}

/**
 * 统一登出：调用服务端登出 → 清理本地状态 → 跳转公共首页。
 * 服务端不可用时降级为本地登出。
 */
export async function logout() {
    try {
        await logoutService();
        ElMessage.success('用户已登出！');
    } catch (e) {
        ElMessage.warning('服务端未响应！执行本地登出！');
    } finally {
        await userInfoStore().clearSessionState();
        const url = window.location.href
        if (url.includes("publicHome")){
            window.location.reload()
        }
        else router.push({name: 'PublicHome'});
    }
}
