package com.villaai.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.villaai.auth.SysPermission;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysPermissionMapper extends BaseMapper<SysPermission> {
    @Select("""
        SELECT DISTINCT p.perm_code FROM sys_permission p
        INNER JOIN sys_role_permission rp ON rp.permission_id = p.id
        INNER JOIN sys_user_role ur ON ur.role_id = rp.role_id
        INNER JOIN sys_role r ON r.id = ur.role_id
        WHERE ur.user_id = #{userId} AND p.deleted = 0 AND r.deleted = 0 AND r.status = 1
    """)
    List<String> findPermCodesByUserId(Long userId);
}
