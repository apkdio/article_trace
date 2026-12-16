package com.articleTraceBack.Controller;

import com.articleTraceBack.Service.AuthorApplyService;
import com.articleTraceBack.config.SiteFeatureProperties;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.Utils.CurrentUser;
import com.articleTraceBack.pojo.AuthorApply;
import com.articleTraceBack.pojo.PageBean;
import com.articleTraceBack.pojo.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import com.articleTraceBack.annotation.RequireRole;
import com.articleTraceBack.constant.ReasonLimits;

/** 作者申请接口（统一前缀 {@code /applyAuthor}）。站长侧统一走 {@code /applyAuthor/manage/**}，便于拦截器按 URL 整体拦截；{@link CurrentUser#requireMaster()} 保留作纵深防御。 */
@RestController
@RequestMapping("/applyAuthor")
public class AuthorApplyController {

    private final AuthorApplyService applyService;
    private final SiteFeatureProperties siteFeatures;

    public AuthorApplyController(AuthorApplyService applyService, SiteFeatureProperties siteFeatures) {
        this.applyService = applyService;
        this.siteFeatures = siteFeatures;
    }

    /** 提交作者申请（body 可选：{@code {"reason": "..."}}） */
    @PostMapping()
    public Result<String> submit(@RequestBody(required = false) Map<String, String> body) {
        // 单用户态下关闭申请入口：注册关了不再有新读者，但**存量账号仍能走到这里**，
        // 不关就是留了个后门
        if (!siteFeatures.isAuthorApplyEnabled()) {
            throw new BusinessException("暂不开放作者申请！");
        }
        Integer userId = currentUserId();
        String reason = (body == null) ? null : body.get("reason");
        applyService.submit(userId, reason);
        return Result.success();
    }

    /** 我的最新申请状态（无申请时 data 为 null） */
    @GetMapping("/mine")
    public Result<AuthorApply> mine() {
        Integer userId = currentUserId();
        return Result.success(applyService.findMine(userId));
    }

    /** 申请列表（站长）；status 不传查全部 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @GetMapping("/manage/list")
    public Result<PageBean<AuthorApply>> list(@RequestParam(required = false) Integer status,
                                              @RequestParam(defaultValue = "1") int pageNum,
                                              @RequestParam(defaultValue = "10") int pageSize) {
        CurrentUser.requireMaster();
        return Result.success(applyService.list(status, pageNum, pageSize));
    }

    /** 审批（站长）：pass=true 通过并提升为作者，false 拒绝 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @PatchMapping("/manage/review/{id}")
    public Result<String> review(@PathVariable int id,
                                 @RequestParam boolean pass,
                                 @RequestParam(required = false) String rejectReason) {
        Integer reviewerId = currentUserId();
        CurrentUser.requireMaster();
        if (rejectReason != null && rejectReason.length() > ReasonLimits.MAX_REASON_LENGTH) {
            throw new BusinessException("拒绝理由过长（最多 " + ReasonLimits.MAX_REASON_LENGTH + " 字）！");
        }
        applyService.review(id, pass, rejectReason, reviewerId);
        return Result.success();
    }

    /** 从 ThreadLocal 取当前登录用户 id（TokenCheck 已校验登录） */
    private Integer currentUserId() {
        return CurrentUser.require().id();
    }

}
