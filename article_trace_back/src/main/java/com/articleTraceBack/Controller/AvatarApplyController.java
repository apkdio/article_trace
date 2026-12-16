package com.articleTraceBack.Controller;

import com.articleTraceBack.Service.AvatarApplyService;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.Utils.CurrentUser;
import com.articleTraceBack.pojo.AvatarApply;
import com.articleTraceBack.pojo.PageBean;
import com.articleTraceBack.pojo.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import com.articleTraceBack.annotation.RequireRole;

/** 头像审核接口（统一前缀 {@code /avatar}）：用户侧查自己的待审状态，站长侧审批走 {@code /avatar/manage/**} 由拦截器统一拦截；提交入口在 {@code PATCH /user/updateUserLogo}。 */
@RestController
@RequestMapping("/avatar")
public class AvatarApplyController {

    /** reject_reason 列长度 */
    private static final int MAX_REASON_LENGTH = 200;

    private final AvatarApplyService avatarApplyService;

    public AvatarApplyController(AvatarApplyService avatarApplyService) {
        this.avatarApplyService = avatarApplyService;
    }

    /** 我的最新提交记录（无提交时 data 为 null） */
    @GetMapping("/mine")
    public Result<AvatarApply> mine() {
        Integer userId = currentUserId();
        return Result.success(avatarApplyService.findMine(userId));
    }

    /** 审核列表（站长）；status 不传查全部 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @GetMapping("/manage/list")
    public Result<PageBean<AvatarApply>> list(@RequestParam(required = false) Integer status,
                                              @RequestParam(defaultValue = "1") int pageNum,
                                              @RequestParam(defaultValue = "10") int pageSize) {
        CurrentUser.requireMaster();
        return Result.success(avatarApplyService.list(status, pageNum, pageSize));
    }

    /** 审批（站长）：pass=true 通过并把待审头像设为用户头像，false 拒绝（需给理由） */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @PatchMapping("/manage/review/{id}")
    public Result<String> review(@PathVariable int id,
                                 @RequestParam boolean pass,
                                 @RequestParam(required = false) String rejectReason) {
        Integer reviewerId = currentUserId();
        CurrentUser.requireMaster();
        if (!pass && (rejectReason == null || rejectReason.isBlank())) {
            throw new BusinessException("拒绝时必须填写理由！");
        }
        if (rejectReason != null && rejectReason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException("拒绝理由过长（最多 " + MAX_REASON_LENGTH + " 字）！");
        }
        avatarApplyService.review(id, pass, rejectReason, reviewerId);
        return Result.success();
    }

    /** 从 ThreadLocal 取当前登录用户 id（TokenCheck 已校验登录） */
    private Integer currentUserId() {
        return CurrentUser.require().id();
    }

}
