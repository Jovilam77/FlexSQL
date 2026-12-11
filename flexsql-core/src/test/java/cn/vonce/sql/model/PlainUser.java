package cn.vonce.sql.model;

import cn.vonce.sql.annotation.SqlColumn;
import cn.vonce.sql.annotation.SqlId;
import cn.vonce.sql.annotation.SqlTable;
import cn.vonce.sql.enumerate.IdType;

/**
 * 安全回归测试专用实体：映射 t_user，不含逻辑删除 / 乐观锁 / 租户等干扰字段。
 * <p>目的是让注入测试只验证「值渲染」这一件事，不被框架的其他特性干扰。</p>
 */
@SqlTable("t_user")
public class PlainUser {

    @SqlId(type = IdType.AUTO)
    @SqlColumn(value = "id")
    private Integer id;

    @SqlColumn(value = "name")
    private String name;

    @SqlColumn(value = "role")
    private String role;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }
}
