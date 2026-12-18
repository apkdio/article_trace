package com.articleTraceBack.pojo;


import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import com.articleTraceBack.constant.ContentLimits;

@Data
public class Article {
    @TableId(type = IdType.AUTO)
    private Integer id;//主键ID

    @NotBlank(message = "标题不能为空！")
    @Size(max = ContentLimits.TITLE_MAX, message = "标题长度不能超过 " + ContentLimits.TITLE_MAX + " 个字符！")
    @Pattern(regexp = "^\\S(.*\\S)?$", message = "标题首尾不能是空格！")
    private String title;//文章标题

    @NotNull(message = "不能为空！")
    @NotEmpty
    @TableField(exist = false)
    private String content;//正文 HTML（请求）/ 列表摘要（响应），不是数据库列
    private String coverImg;//封面图像

    /** 正文对象名前缀：新增时生成一次，之后不再变；对象名由它与版本号拼出 */
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String contentBase;

    /** 已发布版本指针；0 表示从未发布 */
    private Integer contentVersion;

    /** 草稿槽版本：非空表示存在未发布的稿子，读取时优先它；不占历史 */
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private Integer contentDraftVersion;

    @NotNull(message = "不能为空！")
    private Integer state;//发布状态 驳回 3 | 待审核 2 | 已发布1 | 草稿 0

    /** 驳回理由：state=3 时有效；通过发布或作者重新提交后清空 */
    private String rejectReason;

    /** 乐观锁版本号：只允许经 wrapper 的 setSql 自增，请求体里的值不参与 SET */
    @TableField(updateStrategy = FieldStrategy.NEVER, insertStrategy = FieldStrategy.NEVER)
    private Long version;

    @NotNull(message = "不能为空！")
    private Integer categoryId;//文章分类id

    /** 创建人 ID：响应给前端做归属判断，避免依赖会变化的 nickname */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Integer createUser;//创建人ID

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createTime;//创建时间

    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Long views;

    /** 是否命中违禁词（1 命中）—— 只回给审核方，见 {@link #hideSensitiveDetail} */
    private Integer sensitiveHit;

    /** 命中的违禁词，顿号分隔 —— 只回给审核方 */
    private String sensitiveWords;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;//更新时间

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @TableField(exist = false)
    private String createUserName;// 链接创建用户的昵称

    /** 仅详情内部拼 writerInfo 用的作者登录名；不入库、不参与 JSON 输出 */
    @JsonIgnore
    @TableField(exist = false)
    private String authorUsername;

    @TableField(exist = false)
    private String categoryName;//链接文章种类名

    /** 作者卡资料：仅公开详情内联返回；列表接口不填充，不输出 */
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @TableField(exist = false)
    private WriterInfo writerInfo;

    @TableField(exist = false)
    private String coverImgSrc;

    @TableField(exist = false)
    private String coverThumbSrc;

    /** 收藏时间：仅「我的收藏」列表返回 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField(exist = false)
    private LocalDateTime favoriteTime;

    /** 全站点赞数 / 收藏数：仅详情接口填充 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @TableField(exist = false)
    private Long likeCount;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @TableField(exist = false)
    private Long favoriteCount;

    /** 当前登录者是否已点赞 / 收藏：仅详情接口填充，未登录为 false */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @TableField(exist = false)
    private Boolean liked;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @TableField(exist = false)
    private Boolean favorited;

    /** 详情响应只保留 writerInfo 表达作者，内部创建人字段不外露。 */
    public void hideAuthorFields() {
        this.createUser = null;
        this.createUserName = null;
    }

    /** 清掉只该给审核方看的字段（如 {@code sensitiveWords}），面向非站长的响应必须先过这里。 */
    public static void hideSensitiveDetail(List<Article> articles) {
        if (articles == null) {
            return;
        }
        for (Article article : articles) {
            if (article != null) {
                article.setSensitiveHit(null);
                article.setSensitiveWords(null);
            }
        }
    }
}
