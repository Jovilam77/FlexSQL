package cn.vonce.sql.uitls;

import cn.vonce.sql.annotation.SqlColumn;
import cn.vonce.sql.annotation.SqlId;
import cn.vonce.sql.annotation.SqlTable;
import cn.vonce.sql.bean.Insert;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.define.SqlEnum;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.enumerate.JdbcType;
import cn.vonce.sql.enumerate.WhatType;
import cn.vonce.sql.helper.SqlHelper;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.Date;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * jdbcType 分类完整性测试。
 * <p>
 * 背景：{@link SqlBeanUtil#getSqlValue} 依据 {@code whatType} 决定是否给值加单引号。
 * 未被 {@link SqlBeanUtil#whatType(JdbcType)} 识别的常量会落到 {@code OBJECT_TYPE}，
 * 按字符串拼接，于是整数变成 {@code '20'}。MySQL 能隐式转换所以不报错，
 * 但带引号的整型常量与索引列比较属于类型不匹配，可能影响索引使用。
 * </p>
 * <p>
 * 修复前实际遗漏：{@code INT}（MySQL / H2 / SQLServer 用此名）、{@code REAL}、
 * {@code NUMBER}（Oracle）、{@code BOOLEAN}（H2 / Hsql）。
 * </p>
 */
public class SqlJdbcTypeClassifyTest {

    /**
     * 全部数值型常量，必须归入 VALUE_TYPE
     */
    private static final JdbcType[] NUMERIC = {
            JdbcType.TINYINT, JdbcType.SMALLINT, JdbcType.MEDIUMINT, JdbcType.INT,
            JdbcType.INTEGER, JdbcType.BIGINT, JdbcType.LONG, JdbcType.NUMBER, JdbcType.YEAR,
            JdbcType.FLOAT, JdbcType.DOUBLE, JdbcType.REAL, JdbcType.DECIMAL,
            JdbcType.NUMERIC, JdbcType.MONEY, JdbcType.SMALLMONEY
    };

    /**
     * 布尔型常量，必须归入 BOOL_TYPE
     */
    private static final JdbcType[] BOOLEAN_TYPES = {JdbcType.BIT, JdbcType.BOOLEAN};

    @SqlTable(autoAlter = false, value = "t_type_probe")
    public static class TypeProbe {

        @SqlId
        @SqlColumn(value = "id")
        private Long id;

        @SqlColumn(value = "age", remarks = "年龄")
        private Integer age;

        @SqlColumn(value = "amount", remarks = "金额")
        private Double amount;

        @SqlColumn(value = "enabled", remarks = "启用")
        private Boolean enabled;

        @SqlColumn(value = "name", remarks = "名称")
        private String name;

        @SqlColumn(value = "birthday", remarks = "生日")
        private Date birthday;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public Integer getAge() {
            return age;
        }

        public void setAge(Integer age) {
            this.age = age;
        }

        public Double getAmount() {
            return amount;
        }

        public void setAmount(Double amount) {
            this.amount = amount;
        }

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public Date getBirthday() {
            return birthday;
        }

        public void setBirthday(Date birthday) {
            this.birthday = birthday;
        }
    }

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        // 本测试断言字面量渲染（转义/类型分类/条件位置），显式关闭绑定参数；绑定模式由 SqlBindParamTest 覆盖
        config.setUseBindParam(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    private static Insert insert(DbType dbType) {
        Insert insert = new Insert();
        insert.setSqlBeanMeta(meta(dbType));
        return insert;
    }

    /**
     * 数值型常量逐个断言分类，防止将来新增方言映射时再次漏项。
     */
    @Test
    public void numericJdbcTypes_areValueType() {
        for (JdbcType jdbcType : NUMERIC) {
            assertEquals(jdbcType + " 必须是数值类型", WhatType.VALUE_TYPE,
                    SqlBeanUtil.whatType(jdbcType));
        }
    }

    /**
     * 布尔型常量逐个断言分类
     */
    @Test
    public void booleanJdbcTypes_areBoolType() {
        for (JdbcType jdbcType : BOOLEAN_TYPES) {
            assertEquals(jdbcType + " 必须是布尔类型", WhatType.BOOL_TYPE,
                    SqlBeanUtil.whatType(jdbcType));
        }
    }

    /**
     * 回归核心：每种方言用自己对 Integer 字段的真实推断结果拼值，都必须是裸数字。
     * 修复前 MySQL / H2 / SQLServer（INT）、Oracle（NUMBER）会得到 '20'。
     */
    @Test
    public void integerField_isUnquotedOnEveryDialect() throws NoSuchFieldException {
        Field ageField = TypeProbe.class.getDeclaredField("age");
        for (DbType dbType : DbType.values()) {
            JdbcType inferred = dbType.getSqlDialect().getJdbcType(ageField);
            assertEquals(dbType + "：整数常量不能带引号（jdbcType=" + inferred + "）",
                    "20", SqlBeanUtil.getSqlValue(insert(dbType), 20, inferred));
        }
    }

    /**
     * 小数同样不能带引号
     */
    @Test
    public void decimalField_isUnquotedOnEveryDialect() throws NoSuchFieldException {
        Field amountField = TypeProbe.class.getDeclaredField("amount");
        for (DbType dbType : DbType.values()) {
            JdbcType inferred = dbType.getSqlDialect().getJdbcType(amountField);
            assertEquals(dbType + "：小数常量不能带引号（jdbcType=" + inferred + "）",
                    "12.5", SqlBeanUtil.getSqlValue(insert(dbType), 12.5, inferred));
        }
    }

    /**
     * 字符串字段仍然必须带引号，且注入串仍被转义 —— 确认本次改动没有把字符串也放开。
     */
    @Test
    public void stringField_stillQuotedAndEscaped() throws NoSuchFieldException {
        Field nameField = TypeProbe.class.getDeclaredField("name");
        for (DbType dbType : DbType.values()) {
            JdbcType inferred = dbType.getSqlDialect().getJdbcType(nameField);
            String value = SqlBeanUtil.getSqlValue(insert(dbType), "x' OR '1'='1", inferred);
            assertTrue(dbType + "：字符串必须带引号，实际=" + value,
                    value.startsWith("'") && value.endsWith("'"));
            assertFalse(dbType + "：注入串不得原样闭合，实际=" + value,
                    value.contains("' OR '1'='1'"));
        }
    }

    /**
     * 日期字段仍以字面量形式出现，确认分类调整没有波及日期。
     * 注意两处既有设计：
     * <ul>
     *     <li>Oracle 包装成 {@code to_timestamp('...', '格式')}，因此只断言含字面量而非首尾引号</li>
     *     <li>SQLite 把 Date 映射为 {@code INTEGER}（毫秒时间戳），走 VALUE_TYPE 分支的
     *     时间戳处理，得到裸数字</li>
     * </ul>
     */
    @Test
    public void dateField_stillQuoted() throws NoSuchFieldException {
        Field birthdayField = TypeProbe.class.getDeclaredField("birthday");
        Date date = new Date();
        for (DbType dbType : DbType.values()) {
            JdbcType inferred = dbType.getSqlDialect().getJdbcType(birthdayField);
            String value = SqlBeanUtil.getSqlValue(insert(dbType), date, inferred);
            if (dbType == DbType.SQLite) {
                assertTrue("SQLite：日期以毫秒时间戳存储，实际=" + value, value.matches("\\d+"));
                continue;
            }
            int quotes = value.length() - value.replace("'", "").length();
            assertTrue(dbType + "：日期必须以字面量形式出现，实际=" + value, quotes >= 2);
        }
    }

    /**
     * 端到端：生成完整 INSERT 语句，整数与字符串各自形态正确。
     */
    @Test
    public void buildInsertSql_integerUnquotedStringQuoted() {
        for (DbType dbType : new DbType[]{DbType.MySQL, DbType.Postgresql, DbType.Oracle, DbType.SQLServer}) {
            Insert insert = insert(dbType);
            insert.setBeanClass(TypeProbe.class);
            TypeProbe probe = new TypeProbe();
            probe.setId(1L);
            probe.setAge(20);
            probe.setAmount(12.5);
            probe.setEnabled(true);
            probe.setName("alice");
            insert.setBean(probe);

            String sql = SqlHelper.buildInsertSql(insert);
            assertFalse(dbType + "：整数 20 不应带引号，实际 SQL=" + sql, sql.contains("'20'"));
            assertFalse(dbType + "：小数 12.5 不应带引号，实际 SQL=" + sql, sql.contains("'12.5'"));
            assertTrue(dbType + "：字符串 alice 必须带引号，实际 SQL=" + sql, sql.contains("'alice'"));
        }
    }

    /**
     * 枚举字段不受本次分类调整影响：仍然取 code，不取枚举名。
     */
    @Test
    public void enumField_stillUsesCode() throws NoSuchFieldException {
        Field ageField = TypeProbe.class.getDeclaredField("age");
        for (DbType dbType : DbType.values()) {
            JdbcType inferred = dbType.getSqlDialect().getJdbcType(ageField);
            assertEquals(dbType + "：枚举仍须取 code",
                    "1", SqlBeanUtil.getSqlValue(insert(dbType), DemoEnum.ONE, inferred));
        }
    }

    public enum DemoEnum implements SqlEnum<Integer> {
        ONE(1, "一");

        private final Integer code;
        private final String desc;

        DemoEnum(Integer code, String desc) {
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
}
