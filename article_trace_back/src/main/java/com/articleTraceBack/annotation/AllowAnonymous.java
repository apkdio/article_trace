package com.articleTraceBack.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标在 Controller 方法上：允许匿名访问的公开接口。
 * 未标注的接口默认需要登录；带了有效令牌时仍会还原身份（如详情页的 liked/favorited）。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AllowAnonymous {
}
