import {userInfoStore} from "@/stores/userInfo.js";
import router from "@/router/index.js";

export function loginCheck() {
    const username = userInfoStore().username
    if (username) {
        router.push({name: "PublicHome"})
    }
}
