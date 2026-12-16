package com.articleTraceBack.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.articleTraceBack.pojo.User;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface UserMapper extends BaseMapper<User> {
    @Select("select * from user limit #{offset},#{pageSize}")
    List<User> findAllAccountsWithPage(int offset, int pageSize);

    /** 鉴权用轻量读：只取 id / type，核对 JWT 里的身份是否与库中当前用户一致 */
    @Select("select id, type from user where username = #{username}")
    User findAuthIdentityByUsername(@Param("username") String username);
}
