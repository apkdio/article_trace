package com.articleTraceBack.pojo;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import com.articleTraceBack.constant.ContentLimits;

@Data
@TableName("user")
public class User {
    @NotNull
    @TableId(type = IdType.AUTO) // 自增策略使用数据库自增
    private Integer id; // 用户ID

    @NotEmpty(groups = {login.class,update.class})
    @Pattern(regexp = "^\\S{1," + ContentLimits.USERNAME_MAX + "}$",
            message = "为1-" + ContentLimits.USERNAME_MAX + "个非空白字符！")
    private String username; // 用户名（登录名，唯一）

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    // 仅在Java 对象 -> Json 返回前端时不写入 反过来写入该字段
    @Pattern(regexp = "^\\S{1," + ContentLimits.PASSWORD_MAX + "}$",
            message = "为1-" + ContentLimits.PASSWORD_MAX + "个非空白字符！")
    @NotEmpty(groups = login.class)
    private String password; // 用户密码

    // 仅在「修改资料」时必填：注册时后端会自动生成默认昵称
    @NotEmpty(groups = update.class)
    @Size(min = ContentLimits.NICKNAME_MIN, max = ContentLimits.NICKNAME_MAX,
            message = "昵称长度需为 " + ContentLimits.NICKNAME_MIN + "-"
                    + ContentLimits.NICKNAME_MAX + " 个字符！", groups = update.class)
    @Pattern(regexp = "^\\S(.*\\S)?$", message = "昵称首尾不能是空格！", groups = update.class)
    private String nickname; // 昵称（允许重复）

    // 仅「修改资料」时需要：注册走 RegisterUserPojo 自己的校验
    @NotEmpty(groups = update.class)
    @Email(message = "不是一个邮箱格式！", groups = update.class)
    private String email; // 邮箱

    /** 个性签名：只有作者与站长有（读者不开放），内容校验见 ProfileGuard.checkSignature */
    private String signature;

    @TableField("user_pic")
    private String userPic; // 头像

    @TableField("create_time")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime; // 创建日期

    @TableField("update_time")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime; // 更新日期

    @TableField("last_login")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lastLogin; // 最后登录时间

    @NotNull
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private int type; //用户类型 0-站长 1-作者 2-读者

    @TableField(exist = false)
    private int articlesTotal; //发表文章数

    @TableField(exist = false)
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private int rememberMe;

    // 登录防爆破：失败次数超阈值后随登录请求一起提交的图形验证码
    @TableField(exist = false)
    private String captchaId;

    @TableField(exist = false)
    private String captchaCode;

    @TableField(exist = false)
    private String userPicSrc;

    @TableField(exist = false)
    private String userPicThumbSrc;

    public interface login {
    }
    public interface update{}
}
