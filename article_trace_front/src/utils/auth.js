import {ElMessage} from 'element-plus';
import router from '@/router/index.js';
import {userInfoStore} from '@/stores/userInfo.js';
import {logoutService} from '@/api/user.js';
import {STAFF_ROLES} from '@/constants/role.js';
import {clearLogoutPending, markLogoutPending} from '@/utils/session.js';

let logoutInFlight = null

/** 当前用户是否属于指定角色集合 */
export function checkType(roles) {
    return roles.includes(userInfoStore().type);
}

/** 昵称与邮箱是否都已填写（未完善时引导去个人资料） */
export function checkPersonInfo() {
    return Boolean(userInfoStore().nickname && userInfoStore().email);
}

/** 按当前角色进入对应的个人中心 */
export function goPersonalCenter() {
    router.push({name: STAFF_ROLES.includes(userInfoStore().type) ? 'MainPage' : 'ReaderHome'});
}

async function performLogout() {
    markLogoutPending();
    userInfoStore().clearSessionState();
    let timer = null;
    const request = logoutService();
    // 超时后 keepalive 请求仍可能完成，成功时顺手撤掉本地登出屏障
    request.then((response) => {
        if (response.status === 401 || response.ok) clearLogoutPending();
    }).catch(() => {});
    try {
        const response = await Promise.race([
            request,
            new Promise((_, reject) => {
                timer = setTimeout(() => reject(new Error('logout timeout')), 3000);
            })
        ]);
        if (response.status === 401 || response.ok) {
            clearLogoutPending();
            ElMessage.success('用户已登出！');
        } else {
            ElMessage.warning('服务端未响应！执行本地登出！');
        }
    } catch (e) {
        ElMessage.warning('服务端未响应！执行本地登出！');
    } finally {
        if (timer) clearTimeout(timer);
    }
    const url = window.location.href
    if (url.includes("publicHome")) {
        window.location.reload()
    } else router.push({name: 'PublicHome'});
}

/**
 * 统一登出：先清本地状态（不等服务端），再尽力通知服务端清 Cookie/Redis。
 * 服务端 3 秒未响应也直接跳公共首页；服务端未确认时保留本地登出屏障，避免旧 Cookie 自动恢复登录。
 */
export function logout() {
    if (logoutInFlight) return logoutInFlight;
    logoutInFlight = performLogout().finally(() => {
        logoutInFlight = null;
    });
    return logoutInFlight;
}
