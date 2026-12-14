package cn.vonce.sql.security;

import cn.vonce.sql.bean.Alter;
import cn.vonce.sql.bean.ColumnInfo;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.dialect.SqlDialect;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.model.QuotedRemarkUser;
import cn.vonce.sql.provider.SqlBeanProvider;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 注释（remarks）字面量转义验证。
 *
 * <p>表注释 / 列注释是以字符串字面量形式拼进 DDL 的，注释里出现撇号（如 {@code O'Reilly}）
 * 在修复前会直接生成语法错误的 SQL。本类验证：</p>
 * <ul>
 *   <li>注释含单引号时被转成 {@code ''}，引号数量平衡；</li>
 *   <li>注释不含单引号时输出与 1.7.2 完全一致（无回归）；</li>
 *   <li>空注释的历史回退值 {@code ''} 保持不变。</li>
 * </ul>
 *
 * <p>SQLite / Derby 等不支持 {@code COMMENT ON} 的方言，{@code addRemarks} 返回 null，
 * 本类会跳过它们，但会断言「实际产出 SQL 的方言数」有下限，避免全跳过导致空跑。</p>
 */
public class SqlRemarkEscapingTest {

    /** 支持注释语句的方言（不含 SQLite / Derby，它们返回 null） */
    private static final DbType[] DIALECTS = {
            DbType.MySQL, DbType.MariaDB, DbType.Postgresql, DbType.H2,
            DbType.Hsql, DbType.Oracle, DbType.SQLServer, DbType.DB2
    };

    private static String escapeOf(DbType dbType) {
        return (dbType == DbType.MySQL || dbType == DbType.MariaDB) ? "`" : "\"";
    }

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    private static Alter alter(DbType dbType, String columnRemarks) {
        Alter alter = new Alter();
        alter.setSqlBeanMeta(meta(dbType));
        alter.setTable("t_user");
        ColumnInfo columnInfo = new ColumnInfo();
        columnInfo.setName("name");
        columnInfo.setRemarks(columnRemarks);
        alter.setColumnInfo(columnInfo);
        return alter;
    }

    private static int countQuotes(String sql) {
        int n = 0;
        for (int i = 0; i < sql.length(); i++) {
            if (sql.charAt(i) == '\'') {
                n++;
            }
        }
        return n;
    }

    /** 收集实际产出注释 SQL 的方言，返回 [dbType, sql] 对 */
    private static List<Object[]> produced(String remarks) {
        List<Object[]> list = new ArrayList<>();
        for (DbType dbType : DIALECTS) {
            SqlDialect dialect = dbType.getSqlDialect();
            String sql = dialect.addRemarks(false, alter(dbType, remarks), escapeOf(dbType));
            if (sql != null) {
                list.add(new Object[]{dbType, sql});
            }
        }
        return list;
    }

    @Test
    public void remarksWithQuote_isEscapedOnEveryDialect() {
        List<Object[]> list = produced("user's name");
        assertTrue("产出注释 SQL 的方言太少，测试可能空跑：" + list.size(), list.size() >= 6);
        for (Object[] pair : list) {
            DbType dbType = (DbType) pair[0];
            String sql = (String) pair[1];
            assertTrue(dbType + " 注释未转义：" + sql, sql.contains("user''s name"));
            assertEquals(dbType + " 单引号数量不平衡（会生成非法 SQL）：" + sql,
                    0, countQuotes(sql) % 2);
        }
    }

    /** 不含单引号的注释，输出必须与修复前一致 */
    @Test
    public void remarksWithoutQuote_isUnchanged() {
        List<Object[]> list = produced("plain remark");
        assertTrue("产出注释 SQL 的方言太少，测试可能空跑：" + list.size(), list.size() >= 6);
        for (Object[] pair : list) {
            DbType dbType = (DbType) pair[0];
            String sql = (String) pair[1];
            assertTrue(dbType + " 普通注释被改动：" + sql, sql.contains("'plain remark'"));
            assertEquals(dbType + " 普通注释引号不平衡：" + sql, 0, countQuotes(sql) % 2);
        }
    }

    /** 空注释走历史回退值 {@code ''}，不能被再次转义 */
    @Test
    public void blankRemarks_fallbackIsPreserved() {
        List<Object[]> list = produced("");
        assertTrue("产出注释 SQL 的方言太少，测试可能空跑：" + list.size(), list.size() >= 6);
        for (Object[] pair : list) {
            DbType dbType = (DbType) pair[0];
            String sql = (String) pair[1];
            // 空白注释的历史回退值是字符串 "''"（本身已带引号），外面再包一层就是 ''''。
            // 不能对整条 SQL 做 endsWith，SQLServer 是多语句脚本，结尾是分号
            assertTrue(dbType + " 空白注释回退值被改动：" + sql, sql.contains("''''"));
        }
    }

    /** 建表语句里的表注释 / 列注释（MySQL 走 COMMENT 内联分支） */
    @Test
    public void createTableSql_mysql_escapesRemarks() {
        String sql = SqlBeanProvider.createTableSql(meta(DbType.MySQL), QuotedRemarkUser.class);
        System.out.println("[MySQL create] " + sql);
        assertTrue("表注释未转义：" + sql, sql.contains("O''Reilly''s table"));
        assertTrue("列注释未转义：" + sql, sql.contains("user''s name"));
        assertEquals("建表语句引号不平衡：" + sql, 0, countQuotes(sql) % 2);
    }

    /** 非 MySQL 方言的建表语句不应被改坏 */
    @Test
    public void createTableSql_standardDialects_stillBalanced() {
        for (DbType dbType : new DbType[]{DbType.H2, DbType.Postgresql, DbType.SQLite}) {
            String sql = SqlBeanProvider.createTableSql(meta(dbType), QuotedRemarkUser.class);
            assertEquals(dbType + " 建表语句引号不平衡：" + sql, 0, countQuotes(sql) % 2);
        }
    }
}
