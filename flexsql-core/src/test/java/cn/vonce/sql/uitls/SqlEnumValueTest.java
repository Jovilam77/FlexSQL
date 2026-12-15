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
import cn.vonce.sql.helper.SqlHelper;
import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 枚举字段取值测试。
 * <p>
 * 锁住一条规则：<b>实现 {@link SqlEnum} 的字段，拼进 SQL 的永远是 code，与方言无关</b>。
 * </p>
 * <p>
 * 修复前的实际缺陷（PostgreSQL 上必现）：枚举的泛型类型决定 jdbcType 的推断结果，
 * 进而决定 {@code whatType} 走哪个分支，而各方法的映射枚举名并不统一 ——
 * </p>
 * <ul>
 *     <li>PostgreSQL：{@code JavaMapPostgresqlType.INTEGER} → {@code JdbcType.INTEGER}
 *     → {@code whatType} 命中 {@code VALUE_TYPE} → {@code value.toString()} = {@code NORMAL}
 *     （裸标识符），执行时报 {@code column "normal" does not exist}</li>
 *     <li>MySQL：{@code JavaMapMySqlType.INT} → {@code JdbcType.INT}
 *     → {@code whatType(JdbcType)} 的 switch 未列 {@code INT}，落到 {@code OBJECT_TYPE}
 *     → 进 {@code default} 分支，那里原有 {@code instanceof SqlEnum} 判断恰好取到了 code</li>
 * </ul>
 * <p>
 * 也就是说 MySQL 一直只是碰巧正确。因此本类不只测最终值，还专门覆盖
 * <b>「同一种方言下 jdbcType 推断成任何值，结果都必须一致」</b> 这一条。
 * </p>
 */
public class SqlEnumValueTest {

    private static final DbType[] DIALECTS = DbType.values();

    /**
     * Integer 泛型码的枚举，与示例项目 UserStatus 形态一致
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

    /**
     * String 泛型码的枚举：code 是字面量，必须加引号并转义
     */
    public enum Code implements SqlEnum<String> {
        PLAIN("A1", "甲"),
        QUOTED("O'Reilly", "乙"),
        INJECT("x' OR '1'='1", "丙");

        private final String code;
        private final String desc;

        Code(String code, String desc) {
            this.code = code;
            this.desc = desc;
        }

        @Override
        public String getCode() {
            return this.code;
        }

        @Override
        public String getDesc() {
            return this.desc;
        }
    }

    @SqlTable(autoAlter = false, value = "t_enum_user")
    public static class EnumUser {

        @SqlId
        @SqlColumn(value = "id")
        private Long id;

        @SqlColumn(value = "status", remarks = "状态")
        private Status status;

        @SqlColumn(value = "code", remarks = "编码")
        private Code code;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public Status getStatus() {
            return status;
        }

        public void setStatus(Status status) {
            this.status = status;
        }

        public Code getCode() {
            return code;
        }

        public void setCode(Code code) {
            this.code = code;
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
     * Integer 码的枚举，在全部 10 种方言上都必须拼成数字 1，不能是枚举名 NORMAL。
     */
    @Test
    public void integerCodeEnum_sameResultOnEveryDialect() {
        for (DbType dbType : DIALECTS) {
            assertEquals(dbType + "：Integer 码的枚举必须取 code 而非枚举名",
                    "1", SqlBeanUtil.getSqlValue(insert(dbType), Status.NORMAL));
        }
    }

    /**
     * 核心回归：用各方言对枚举字段的真实 jdbcType 推断结果去调用。
     * PostgreSQL 推断为 INTEGER（修复前会生成 NORMAL），MySQL 推断为 null。
     */
    @Test
    public void integerCodeEnum_realInferredJdbcTypeDoesNotMatter() throws NoSuchFieldException {
        Field statusField = EnumUser.class.getDeclaredField("status");
        for (DbType dbType : DIALECTS) {
            JdbcType inferred = dbType.getSqlDialect().getJdbcType(statusField);
            assertEquals(dbType + "：按真实推断的 jdbcType=" + inferred + " 取值，结果必须是 1",
                    "1", SqlBeanUtil.getSqlValue(insert(dbType), Status.NORMAL, inferred));
        }
    }

    /**
     * 穷举：jdbcType 传任何值（含 null 与 NOTHING），枚举结果都必须一致。
     * 修复前只要 jdbcType 落在数值类型上，Integer 码的枚举就会退化成枚举名。
     */
    @Test
    public void integerCodeEnum_anyJdbcTypeYieldsSameValue() {
        for (DbType dbType : DIALECTS) {
            for (JdbcType jdbcType : JdbcType.values()) {
                assertEquals(dbType + " + jdbcType=" + jdbcType,
                        "1", SqlBeanUtil.getSqlValue(insert(dbType), Status.NORMAL, jdbcType));
            }
            assertEquals(dbType + " + jdbcType=null",
                    "1", SqlBeanUtil.getSqlValue(insert(dbType), Status.NORMAL, null));
        }
    }

    /**
     * String 码的枚举：code 是字面量，必须带单引号。
     */
    @Test
    public void stringCodeEnum_isQuoted() {
        for (DbType dbType : DIALECTS) {
            assertEquals(dbType + "：String 码必须作为字符串字面量",
                    "'A1'", SqlBeanUtil.getSqlValue(insert(dbType), Code.PLAIN));
        }
    }

    /**
     * String 码里的单引号必须按方言转义，不能因为来自枚举就跳过转义。
     */
    @Test
    public void stringCodeEnum_quoteIsEscaped() {
        assertEquals("MySQL：反斜杠转义", "'O\\'Reilly'",
                SqlBeanUtil.getSqlValue(insert(DbType.MySQL), Code.QUOTED));
        assertEquals("PostgreSQL：单引号双写", "'O''Reilly'",
                SqlBeanUtil.getSqlValue(insert(DbType.Postgresql), Code.QUOTED));
        assertEquals("SQLServer：单引号双写", "'O''Reilly'",
                SqlBeanUtil.getSqlValue(insert(DbType.SQLServer), Code.QUOTED));
    }

    /**
     * String 码里的注入串同样要被转义，整串成为完整字面量。
     */
    @Test
    public void stringCodeEnum_injectionPayloadIsEscaped() {
        assertEquals("PostgreSQL：注入串整串落在引号内", "'x'' OR ''1''=''1'",
                SqlBeanUtil.getSqlValue(insert(DbType.Postgresql), Code.INJECT));
        assertEquals("MySQL：反斜杠转义", "'x\\' OR \\'1\\'=\\'1'",
                SqlBeanUtil.getSqlValue(insert(DbType.MySQL), Code.INJECT));
    }

    /**
     * code 为 null 时按 NULL 处理，不能拼出 "null" 字符串。
     */
    @Test
    public void nullCodeEnum_rendersNull() {
        assertEquals("UNKNOWN", "NULL",
                SqlBeanUtil.getSqlValue(insert(DbType.Postgresql), NullCode.UNKNOWN));
    }

    public enum NullCode implements SqlEnum<Integer> {
        UNKNOWN(null, "未知");

        private final Integer code;
        private final String desc;

        NullCode(Integer code, String desc) {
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

    /**
     * 端到端：直接把实体交给 SqlHelper 生成 INSERT 语句。
     * 断言语句里出现的是 code，而不是枚举名。
     */
    @Test
    public void buildInsertSql_rendersCodeInsteadOfEnumName() {
        for (DbType dbType : new DbType[]{DbType.MySQL, DbType.Postgresql, DbType.SQLServer, DbType.Oracle}) {
            Insert insert = insert(dbType);
            insert.setBeanClass(EnumUser.class);
            EnumUser user = new EnumUser();
            user.setId(1L);
            user.setStatus(Status.NORMAL);
            user.setCode(Code.PLAIN);
            insert.setBean(user);

            String sql = SqlHelper.buildInsertSql(insert);
            assertTrue(dbType + "：INSERT 语句必须包含状态码 1，实际 SQL=" + sql,
                    sql.contains("(1,") || sql.contains(", 1,") || sql.contains("1 )") || sql.contains("1)"));
            assertFalse(dbType + "：INSERT 语句不得出现枚举名 NORMAL，实际 SQL=" + sql,
                    sql.contains("NORMAL"));
            assertFalse(dbType + "：INSERT 语句不得出现枚举名 PLAIN，实际 SQL=" + sql,
                    sql.contains("PLAIN"));
        }
    }
}
