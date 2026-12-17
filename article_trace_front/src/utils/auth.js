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
 * 统一登出：先清本地状态（不等服务端），再尽力通知服务端清 Cookie/Redis。
 * 服务端 3 秒未响应也直接跳公共首页，避免退出按钮长时间卡住。
 */
export async function logout() {
    userInfoStore().clearSessionState();
    try {
        await Promise.race([
            logoutService(),
            new Promise((_, reject) => setTimeout(() => reject(new Error('logout timeout')), 3000))
        ]);
        ElMessage.success('用户已登出！');
    } catch (e) {
        ElMessage.warning('服务端未响应！执行本地登出！');
    }
    const url = window.location.href
    if (url.includes("publicHome")) {
        window.location.reload()
    } else router.push({name: 'PublicHome'});
}
