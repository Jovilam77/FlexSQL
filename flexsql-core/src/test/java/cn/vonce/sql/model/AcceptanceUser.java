package cn.vonce.sql.model;

import cn.vonce.sql.annotation.SqlColumn;
import cn.vonce.sql.annotation.SqlId;
import cn.vonce.sql.annotation.SqlTable;
import cn.vonce.sql.define.SqlEnum;
import cn.vonce.sql.enumerate.IdType;

/**
 * 嵌入式真库验收专用实体：映射 T_USER。
 * <p>字段刻意覆盖三类被修复的路径：</p>
 * <ul>
 *     <li>{@code name} / {@code role}：字符串，验证注入转义</li>
 *     <li>{@code status}：实现 {@link SqlEnum} 的枚举，验证取 code 而非枚举名</li>
 *     <li>{@code age}：Integer，验证数值不带引号</li>
 * </ul>
 */
@SqlTable("T_USER")
public class AcceptanceUser {

    @SqlId(type = IdType.AUTO)
    @SqlColumn("ID")
    private Integer id;

    @SqlColumn("NAME")
    private String name;

    @SqlColumn("ROLE")
    private String role;

    @SqlColumn("STATUS")
    private Status status;

    @SqlColumn("AGE")
    private Integer age;

    /**
     * Integer 码枚举，与示例项目 UserStatus 同形态
     */
    public enum Status implements SqlEnum<Integer> {
        DISABLE(0, "禁用"),
        NORMAL(1, "正常");

        private final Integer code;
        private final String desc;

        Status(Integer code, String desc) {
            this.code = code;
            this.desc = desc;
        }

        @Override
        public Integer getCode() {
            return this.code;
        }

        @Override
        public String getDesc() {
            return this.desc;
        }
    }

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

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Integer getAge() {
        return age;
    }

    public void setAge(Integer age) {
        this.age = age;
    }
}
