package cn.vonce.sql.model;

import cn.vonce.sql.annotation.SqlColumn;
import cn.vonce.sql.annotation.SqlId;
import cn.vonce.sql.annotation.SqlTable;
import cn.vonce.sql.enumerate.IdType;

/**
 * 注释里带单引号的实体，用于验证 DDL / COMMENT 语句的字面量转义。
 * <p>表名和列名故意不含特殊字符，保证断言只命中「注释转义」这一件事。</p>
 */
@SqlTable(value = "t_quoted_remark", remarks = "O'Reilly's table")
public class QuotedRemarkUser {

    @SqlId(type = IdType.NORMAL)
    @SqlColumn(value = "id")
    private Integer id;

    @SqlColumn(value = "name", remarks = "user's name")
    private String name;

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
}
