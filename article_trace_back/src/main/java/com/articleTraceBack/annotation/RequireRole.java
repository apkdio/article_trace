package com.articleTraceBack.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标在 Controller 方法上：要求登录且角色（user.type）在允许列表内。
 * 未标注的接口默认需要登录、不限角色；角色不在列表内由拦截器返回 403。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireRole {
    /** 允许访问的角色，取值见 {@code CurrentUser.ROLE_*} */
    int[] value();
}
