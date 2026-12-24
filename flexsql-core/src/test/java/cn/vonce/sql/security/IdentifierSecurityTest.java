package cn.vonce.sql.security;

import cn.vonce.sql.bean.Backup;
import cn.vonce.sql.bean.Column;
import cn.vonce.sql.bean.Common;
import cn.vonce.sql.bean.Copy;
import cn.vonce.sql.bean.Select;
import cn.vonce.sql.bean.Update;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.enumerate.SqlSort;
import cn.vonce.sql.exception.SqlBeanException;
import cn.vonce.sql.helper.Cond;
import cn.vonce.sql.model.AcceptanceUser;
import cn.vonce.sql.provider.SqlBeanProvider;
import cn.vonce.sql.uitls.SqlBeanUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 标识符位置（无法使用绑定参数）安全校验与转义回归测试。
 * <p>
 * 绑定参数只保护「值位置」；表名、列名、别名、ORDER BY / GROUP BY 列名、条件字段名等
 * 标识符位置只能靠合法标识符校验 + 引号转义。原生表达式走 {@code orderByRaw / groupByRaw /
 * columnRaw} 或直接传对象，不在校验范围内（需调用方保证不含外部输入）。
 * </p>
 */
public class IdentifierSecurityTest {

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    private static Select baseSelect(DbType dbType) {
        Select select = new Select();
        select.setSqlBeanMeta(meta(dbType));
        select.setBeanClass(AcceptanceUser.class);
        select.table("T_USER");
        return select;
    }

    private static String build(Select select, DbType dbType, List<Object> params) {
        return SqlBeanProvider.selectSql(meta(dbType), AcceptanceUser.class, null, select, params);
    }

    private static String build(Select select, DbType dbType) {
        return build(select, dbType, new ArrayList<>());
    }

    private static void assertRejected(Runnable action, String expectedFragment) {
        try {
            action.run();
            fail("应拒绝非法标识符，但未抛异常");
        } catch (SqlBeanException e) {
            assertTrue("异常信息应包含 [" + expectedFragment + "]，实际：" + e.getMessage(),
                    e.getMessage() != null && e.getMessage().contains(expectedFragment));
        }
    }

    @Test
    public void identifierRegex_unicodeAndInjection() {
        // 合法标识符（含中文、$、#）
        assertTrue(SqlBeanUtil.isValidSqlIdentifier("t_user"));
        assertTrue(SqlBeanUtil.isValidSqlIdentifier("用户表"));
        assertTrue(SqlBeanUtil.isValidSqlIdentifier("#temp"));
        assertTrue(SqlBeanUtil.isValidSqlIdentifier("_col$1"));
        // 非法标识符：空白、分号、引号、注释、数字开头
        assertFalse(SqlBeanUtil.isValidSqlIdentifier("t_user; DROP TABLE x"));
        assertFalse(SqlBeanUtil.isValidSqlIdentifier("t user"));
        assertFalse(SqlBeanUtil.isValidSqlIdentifier("u\""));
        assertFalse(SqlBeanUtil.isValidSqlIdentifier("id--"));
        assertFalse(SqlBeanUtil.isValidSqlIdentifier("1abc"));
        assertFalse(SqlBeanUtil.isValidSqlIdentifier(""));
        assertFalse(SqlBeanUtil.isValidSqlIdentifier(null));
        // 列引用：允许 别名.列名，最多一段限定
        assertTrue(SqlBeanUtil.isValidSqlColumnReference("u.user_name"));
        assertTrue(SqlBeanUtil.isValidSqlColumnReference("年龄"));
        assertFalse(SqlBeanUtil.isValidSqlColumnReference("u.name.x"));
        assertFalse(SqlBeanUtil.isValidSqlColumnReference("id DESC"));
        assertFalse(SqlBeanUtil.isValidSqlColumnReference("id; DROP TABLE t_user"));
        assertFalse(SqlBeanUtil.isValidSqlColumnReference("u.(SELECT 1)"));
    }

    @Test
    public void orderByAndGroupBy_rejectInjectionPayloads() {
        final DbType dbType = DbType.MySQL;
        assertRejected(() -> baseSelect(dbType).orderByDesc("id; DROP TABLE t_user"), "ORDER BY");
        assertRejected(() -> baseSelect(dbType).orderByAsc("(SELECT 1)"), "ORDER BY");
        assertRejected(() -> baseSelect(dbType).orderBy("id DESC, (SELECT 1)", SqlSort.ASC), "ORDER BY");
        assertRejected(() -> baseSelect(dbType).orderBy("u.id OR 1=1", SqlSort.ASC), "ORDER BY");
        assertRejected(() -> baseSelect(dbType).groupBy("id; DROP TABLE t_user"), "GROUP BY");
        assertRejected(() -> baseSelect(dbType).groupBy("CASE WHEN 1=1 THEN 1 END"), "GROUP BY");
        assertRejected(() -> baseSelect(dbType).groupBy("bad alias", "id"), "表别名");
    }

    @Test
    public void orderByAndGroupBy_allowQualifiedAndUnicodeIdentifiers() {
        Select select = baseSelect(DbType.MySQL);
        select.orderBy("u.age", SqlSort.DESC);
        select.orderByDesc("年龄");
        select.groupBy("u.role");
        String sql = build(select, DbType.MySQL);
        assertTrue(sql, sql.contains("u.age DESC"));
        assertTrue(sql, sql.contains("年龄"));
        assertTrue(sql, sql.contains("u.role"));
    }

    @Test
    public void columnAndTable_rejectInjectionPayloads() {
        final DbType dbType = DbType.H2;
        assertRejected(() -> baseSelect(dbType).column("id; DROP TABLE t_user"), "查询列名");
        assertRejected(() -> baseSelect(dbType).column("COUNT(*)", "cnt"), "查询列名");
        assertRejected(() -> baseSelect(dbType).column("u", "id", "bad alias"), "列别名");
        assertRejected(() -> baseSelect(dbType).column(new String[]{"id", "id FROM T_USER --"}), "查询列名");
        assertRejected(() -> baseSelect(dbType).table("T_USER; DROP TABLE T_USER"), "表名");
        assertRejected(() -> baseSelect(dbType).table("my schema", "T_USER", "u"), "Schema");
        assertRejected(() -> baseSelect(dbType).table("T_USER", "u;--"), "表别名");
        assertRejected(() -> new Common().setTable("T_USER; DROP TABLE T_USER"), "表名");
        assertRejected(() -> new Update<>().set("id; DROP TABLE t_user", 1), "SET 列名");
        assertRejected(() -> new Backup().setTargetTableName("bak; DROP TABLE t_user"), "目标表表名");
        assertRejected(() -> new Copy().setTargetTableName("cpy; DROP TABLE t_user"), "目标表表名");
    }

    @Test
    public void condStringField_rejectInjectionPayloads() {
        assertRejected(() -> Cond.eq("id; DROP TABLE t_user", 1), "条件列名");
        assertRejected(() -> Cond.eq("bad alias", "id", 1), "表别名");
        assertRejected(() -> Cond.eq("(SELECT 1)", 1), "条件列名");
        // 别名.列名 允许
        assertEquals("u.age", Cond.eq("u.age", 1).getColumn().getName());
    }

    @Test
    public void joinTable_rejectInjectionPayloadAtRender() {
        final Select select = baseSelect(DbType.MySQL);
        select.innerJoin("T_USER; DROP TABLE T_USER", "u");
        List<Object> params = new ArrayList<>();
        assertRejected(() -> build(select, DbType.MySQL, params), "关联表名");

        final Select badAlias = baseSelect(DbType.MySQL);
        badAlias.leftJoin("T_ESSAY", "e; --");
        assertRejected(() -> build(badAlias, DbType.MySQL, new ArrayList<>()), "关联表别名");
    }

    @Test
    public void rawEscapeHatches_allowExpressionsOnlyExplicitly() {
        Select select = baseSelect(DbType.MySQL);
        select.orderByRaw("FIELD(status, 1, 2) DESC");
        select.groupByRaw("DATE(create_time)");
        select.columnRaw("1 AS n");
        select.columnRaw("n + 1", "next");
        String sql = build(select, DbType.MySQL);
        assertTrue(sql, sql.contains("ORDER BY FIELD(status, 1, 2) DESC"));
        assertTrue(sql, sql.contains("GROUP BY DATE(create_time)"));
        assertTrue(sql, sql.contains("1 AS n"));
        assertTrue(sql, sql.contains("(n + 1) AS `next`"));
        // 原生片段未指定方向时不得自动追加 ASC
        assertFalse(sql, sql.contains("FIELD(status, 1, 2) DESC ASC"));

        Select withSort = baseSelect(DbType.MySQL);
        withSort.orderByRaw("LENGTH(name)", SqlSort.DESC);
        String sql2 = build(withSort, DbType.MySQL);
        assertTrue(sql2, sql2.contains("ORDER BY LENGTH(name) DESC"));
    }

    @Test
    public void quoteIdentifier_doublesEmbeddedQuote() {
        assertEquals("\"a\"\"b\"", SqlBeanUtil.quoteIdentifier("a\"b", "\""));
        assertEquals("`a``b`", SqlBeanUtil.quoteIdentifier("a`b", "`"));
        assertEquals("`name`", SqlBeanUtil.quoteIdentifier("name", "`"));
        assertEquals("\"name\"", SqlBeanUtil.quoteIdentifier("name", "\""));
    }

    @Test
    public void objectApi_embeddedQuotesInAliasAreDoubled() {
        // 列别名通过 Column 对象绕过字符串入口校验，渲染时仍必须把内部引号加倍，防止逃出标识符引号
        Select select = baseSelect(DbType.MySQL);
        select.column(new Column("", "NAME", "a`b"));
        String mysqlSql = build(select, DbType.MySQL);
        assertTrue(mysqlSql, mysqlSql.contains("AS `a``b`"));

        // 条件列的表别名/列名同理（标准 SQL 双引号）
        Select h2Select = baseSelect(DbType.H2);
        h2Select.where().eq(new Column("u\" OR 1=1 --", "ID", ""), 1);
        String h2Sql = build(h2Select, DbType.H2);
        assertTrue(h2Sql, h2Sql.contains("\"u\"\" OR 1=1 --\".\"ID\""));
        assertFalse("别名引号不得提前闭合导致 OR 1=1 脱离引号: " + h2Sql,
                h2Sql.contains("\"u\" OR 1=1 --"));
    }

    @Test
    public void unicodeAliasAndChineseTableName_stillWork() {
        Select select = baseSelect(DbType.H2);
        select.table("用户表");
        select.column("NAME", "用户名");
        String sql = build(select, DbType.H2);
        assertTrue(sql, sql.contains("FROM 用户表"));
        assertTrue(sql, sql.contains("\"用户名\""));

        Select aliasSelect = baseSelect(DbType.H2);
        aliasSelect.table("T_USER", "u");
        aliasSelect.column("u", "NAME", "用户名称");
        String sql2 = build(aliasSelect, DbType.H2);
        assertTrue(sql2, sql2.contains("\"u\".\"NAME\"") && sql2.contains("AS \"用户名称\""));
    }

    @Test
    public void rawWhere_stringFragmentIsRaw_butPlaceholderValuesAreStillBound() {
        String payload = "x' OR 1=1 --";
        Select select = baseSelect(DbType.MySQL);
        select.where("NAME = ?", payload);
        List<Object> params = new ArrayList<>();
        String sql = build(select, DbType.MySQL, params);
        assertTrue(sql, sql.contains("NAME = ?"));
        assertFalse("原生占位符的值不得拼进 SQL: " + sql, sql.contains("OR 1=1"));
        assertEquals(1, params.size());
        assertEquals(payload, params.get(0));
    }
}
