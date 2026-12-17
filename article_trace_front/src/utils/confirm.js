import {ElMessage, ElMessageBox} from 'element-plus';
import {deleteAccountService} from '@/api/user.js';
import {errorText} from '@/utils/errorText.js';

/**
 * 弹窗输入站长密码。
 */
export function promptMasterPassword() {
    return ElMessageBox.prompt('请输入站长密码!', '提示', {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        type: 'warning',
        showCancelButton: true,
        buttonSize: 'default',
        inputType: 'password'
    });
}

/**
 * 注销账号：二次确认并校验站长密码；成功返回 true，取消或失败返回 false。
 */
export async function confirmDeleteAccount(id, username) {
    try {
        await ElMessageBox.confirm(
            `将会永久删除该账号：\n${username} 此操作不可恢复！`,
            '删除该账号？',
            {
                confirmButtonText: '确认删除',
                cancelButtonText: '取消',
                type: 'warning',
                showCancelButton: true,
                closeOnClickModal: false,
                closeOnPressEscape: false,
                showClose: false,
                center: true,
                customStyle: {textAlign: 'center'}
            }
        )
    } catch {
        ElMessage.info('取消删除！');
        return false;
    }
    let password;
    try {
        ({value: password} = await promptMasterPassword());
    } catch {
        ElMessage.info('取消删除！');
        return false;
    }
    try {
        const result = await deleteAccountService(id, `${password}`);
        if (result.code === 0) {
            ElMessage.success('删除成功！');
            return true;
        }
        ElMessage.error(errorText(result.message, '删除失败'));
        return false;
    } catch (err) {
        const status = err?.response?.status;
        if (status !== 401 && status !== 403) {
            ElMessage.error('服务端响应失败！');
        }
        return false;
    }
}

/**
 * 弹窗提示「请先完善个人信息」，确认后跳转个人资料页。
 */
export function confirmCompleteProfile(router) {
    return ElMessageBox.confirm('请先完善个人信息！', '提示', {
        type: 'warning',
        confirmButtonText: '确认',
        showCancelButton: false,
        closeOnClickModal: false,
        closeOnPressEscape: false,
        showClose: false,
        center: true,
        customStyle: {textAlign: 'center'}
    }).then(() => {
        router.push({name: 'UserInfo'});
    });
}
