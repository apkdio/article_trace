package com.articleTraceBack.Controller;

import com.articleTraceBack.Service.ProfileApplyService;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.Utils.CurrentUser;
import com.articleTraceBack.pojo.PageBean;
import com.articleTraceBack.pojo.ProfileApply;
import com.articleTraceBack.pojo.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import com.articleTraceBack.annotation.RequireRole;

/** 昵称 / 个签审核接口（前缀 {@code /profile}）：提交入口在 {@code PATCH /user/update}，站长审批走 {@code /profile/manage/**}。 */
@RestController
@RequestMapping("/profile")
public class ProfileApplyController {

    /** reject_reason 列长度 */
    private static final int MAX_REASON_LENGTH = 200;

    private final ProfileApplyService profileApplyService;

    public ProfileApplyController(ProfileApplyService profileApplyService) {
        this.profileApplyService = profileApplyService;
    }

    /** 审核列表（站长）；status 不传查全部 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @GetMapping("/manage/list")
    public Result<PageBean<ProfileApply>> list(@RequestParam(required = false) Integer status,
                                               @RequestParam(defaultValue = "1") int pageNum,
                                               @RequestParam(defaultValue = "10") int pageSize) {
        CurrentUser.requireMaster();
        return Result.success(profileApplyService.list(status, pageNum, pageSize));
    }

    /** 审批（站长）：pass=true 通过、把待审值写回 user 并起 7 天锁定期；false 拒绝（需给理由） */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @PatchMapping("/manage/review/{id}")
    public Result<String> review(@PathVariable int id,
                                 @RequestParam boolean pass,
                                 @RequestParam(required = false) String rejectReason) {
        CurrentUser.requireMaster();
        Integer reviewerId = currentUserId();
        if (!pass && (rejectReason == null || rejectReason.isBlank())) {
            throw new BusinessException("拒绝时必须填写理由！");
        }
        if (rejectReason != null && rejectReason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException("拒绝理由过长（最多 " + MAX_REASON_LENGTH + " 字）！");
        }
        profileApplyService.review(id, pass, rejectReason, reviewerId);
        return Result.success();
    }

    /** 从 ThreadLocal 取当前登录用户 id（TokenCheck 已校验登录） */
    private Integer currentUserId() {
        return CurrentUser.require().id();
    }

}
