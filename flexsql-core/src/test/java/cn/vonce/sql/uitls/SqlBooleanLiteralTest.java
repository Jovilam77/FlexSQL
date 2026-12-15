package cn.vonce.sql.uitls;

import cn.vonce.sql.bean.Insert;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.enumerate.JdbcType;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * 布尔值字面量的方言测试。
 * <p>
 * 背景（Oracle 21c 真库实测暴露）：{@code DELETED} 这类 Boolean 字段，Oracle 方言把它映射成
 * {@code NUMBER} 列、SQLServer 映射成 {@code BIT} 列。{@link SqlBeanUtil#getSqlValue} 起初
 * <b>只按 jdbcType 推断 whatType</b>，于是 Boolean 落到 {@code VALUE_TYPE}，
 * {@code value.toString()} 直接拼出裸 {@code false}：
 * </p>
 * <pre>
 * INSERT ALL INTO T_USER(... "DELETED" ...) VALUES(..., NULL, false, NULL, ...)
 * ORA-00904: "FALSE": 标识符无效
 * </pre>
 * <p>
 * 21c 的 SQL 里没有 boolean 字面量，插入整体失败，基准数据一行都进不去。
 * 同一个字段在 WHERE 里走的是 {@code whatType(Class)} → {@code BOOL_TYPE}，
 * 渲染成 {@code ("t_user"."DELETED" = 0)} 是对的 —— 两条路径结果必须一致。
 * </p>
 */
public class SqlBooleanLiteralTest {

    /**
     * Boolean 可能落到的列类型：Oracle 的 NUMBER、大多数人方言的 SMALLINT、
     * SQLServer 的 BIT、H2/Hsql 的 BOOLEAN、MySQL 的 TINYINT/INT。
     */
    private static final JdbcType[] BOOLEAN_COLUMNS = {
            JdbcType.NUMBER, JdbcType.SMALLINT, JdbcType.TINYINT, JdbcType.INT,
            JdbcType.INTEGER, JdbcType.BIT, JdbcType.BOOLEAN
    };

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
     * 核心回归：布尔值在任何列类型上都不能渲染成裸 true/false，
     * H2 / Hsql（自身有 BOOLEAN 类型）除外。
     */
    @Test
    public void booleanValue_neverBareOnDialectsWithoutBooleanLiteral() {
        for (DbType dbType : DbType.values()) {
            boolean supportsLiteral = dbType == DbType.H2 || dbType == DbType.Hsql;
            for (JdbcType column : BOOLEAN_COLUMNS) {
                String f = SqlBeanUtil.getSqlValue(insert(dbType), Boolean.FALSE, column);
                String t = SqlBeanUtil.getSqlValue(insert(dbType), Boolean.TRUE, column);
                if (supportsLiteral) {
                    assertEquals(dbType + "/" + column + "：H2 与 Hsql 有 BOOLEAN 类型，用字面量",
                            "false", f);
                    assertEquals(dbType + "/" + column + "：H2 与 Hsql 有 BOOLEAN 类型，用字面量",
                            "true", t);
                    continue;
                }
                assertFalse(dbType + "/" + column + "：不得出现裸 false（Oracle 会报 ORA-00904），实际=" + f,
                        "false".equals(f));
                assertFalse(dbType + "/" + column + "：不得出现裸 true，实际=" + t,
                        "true".equals(t));
            }
        }
    }

    /**
     * Oracle 唯一取值：NUMBER 列上必须是 0 / 1，且不能带引号（列是数值型）。
     */
    @Test
    public void oracle_booleanOnNumberColumn_rendersNumber() {
        for (JdbcType column : BOOLEAN_COLUMNS) {
            assertEquals("Oracle/" + column + "：false 必须是 0",
                    "0", SqlBeanUtil.getSqlValue(insert(DbType.Oracle), Boolean.FALSE, column));
            assertEquals("Oracle/" + column + "：true 必须是 1",
                    "1", SqlBeanUtil.getSqlValue(insert(DbType.Oracle), Boolean.TRUE, column));
        }
    }

    /**
     * PostgreSQL 的既有约定：布尔以带引号的 '1' / '0' 落库（历史行为，不能变）。
     */
    @Test
    public void postgresql_keepsQuotedNumericBoolean() {
        for (JdbcType column : BOOLEAN_COLUMNS) {
            assertEquals("Postgresql/" + column + "：沿用既有的 '0'",
                    "'0'", SqlBeanUtil.getSqlValue(insert(DbType.Postgresql), Boolean.FALSE, column));
            assertEquals("Postgresql/" + column + "：沿用既有的 '1'",
                    "'1'", SqlBeanUtil.getSqlValue(insert(DbType.Postgresql), Boolean.TRUE, column));
        }
    }

    /**
     * 其余方言统一裸 0 / 1 —— 与修复前 Boolean 走 whatType(Class) 时的输出一致，
     * 确保本次只纠正「Boolean 被列类型带偏」这一种情形，没有改动正常路径。
     */
    @Test
    public void otherDialects_renderPlainZeroOne() {
        DbType[] others = {DbType.MySQL, DbType.MariaDB, DbType.SQLServer, DbType.DB2,
                DbType.SQLite, DbType.Derby};
        for (DbType dbType : others) {
            for (JdbcType column : BOOLEAN_COLUMNS) {
                assertEquals(dbType + "/" + column + "：false 必须是 0",
                        "0", SqlBeanUtil.getSqlValue(insert(dbType), Boolean.FALSE, column));
                assertEquals(dbType + "/" + column + "：true 必须是 1",
                        "1", SqlBeanUtil.getSqlValue(insert(dbType), Boolean.TRUE, column));
            }
        }
    }

    /**
     * 无 jdbcType 时（普通条件拼接）行为不变，确认改动没有影响 null 分支。
     */
    @Test
    public void withoutJdbcType_usesValueType() {
        assertEquals("1", SqlBeanUtil.getSqlValue(insert(DbType.Oracle), Boolean.TRUE));
        assertEquals("0", SqlBeanUtil.getSqlValue(insert(DbType.Oracle), Boolean.FALSE));
        assertEquals("NULL", SqlBeanUtil.getSqlValue(insert(DbType.Oracle), null));
    }
}
