import {userInfoStore} from "@/stores/userInfo.js";
import router from "@/router/index.js";

export async function loginCheck() {
    // 以统一的会话引导结果为准，避免本地持久化 username 过期时误跳公共页
    if (await userInfoStore().bootstrapSession({maxAge: 30_000})) {
        router.push({name: "PublicHome"})
    }
}
