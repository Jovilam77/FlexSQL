package cn.vonce.sql.dialect;

import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * {@code getTableListSql} 的表名过滤**位置**验证。
 *
 * <p>起因：Oracle 方言把 {@code t.table_name = '...'} 拼在了 LEFT JOIN 的 ON 子句里。
 * ON 上的谓词只影响被连接表（{@code user_tab_comments}）能否匹配，
 * 并不约束驱动表（{@code user_tables}），因此 {@code getTableList(schema, "T_USER")}
 * 实际返回当前用户下的**全部表**——不报错、静默多返回，最难发现的那一类。</p>
 *
 * <p>实测证据（Oracle 21c XE）：修复前 {@code /probe/tables?schema=FLEXSQL&table=T_USER}
 * 返回 {@code rows:2, names:[T_USER, T_ESSAY]}；修复后返回 1 行。</p>
 *
 * <p>这里对 10 个方言统一断言「表名字面量必须出现在 WHERE 之后」，
 * 防止任何方言再把这个条件写回 JOIN 的 ON 里。</p>
 */
public class TableListFilterPlacementTest {

    private static final DbType[] DIALECTS = {
            DbType.MySQL, DbType.MariaDB, DbType.Postgresql, DbType.SQLite, DbType.H2,
            DbType.Hsql, DbType.Derby, DbType.Oracle, DbType.SQLServer, DbType.DB2
    };

    private static final String TABLE = "T_USER";

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    /** 表名过滤必须落在 WHERE 之后；落在 WHERE 之前意味着它处在 JOIN 的 ON 里，不会限制结果集 */
    @Test
    public void tableNameFilter_mustBeAfterWhere() {
        for (DbType dbType : DIALECTS) {
            String sql = dbType.getSqlDialect().getTableListSql(meta(dbType), null, TABLE);

            int whereIdx = sql.indexOf(" WHERE ");
            int nameIdx = sql.indexOf("'" + TABLE + "'");

            assertTrue(dbType + " 元数据查询里没有表名字面量：" + sql, nameIdx >= 0);
            assertTrue(dbType + " 元数据查询没有 WHERE 子句：" + sql, whereIdx >= 0);
            assertTrue(dbType + " 表名过滤出现在 WHERE 之前（会被 LEFT JOIN 的 ON 吞掉，导致返回全量表）：" + sql,
                    nameIdx > whereIdx);
        }
    }

    /** 不传表名时不应凭空出现 WHERE 之后的条件（避免拼出非法 SQL） */
    @Test
    public void withoutTableName_noDanglingCondition() {
        for (DbType dbType : DIALECTS) {
            String sql = dbType.getSqlDialect().getTableListSql(meta(dbType), null, null);
            assertTrue(dbType + " 空表名时 SQL 仍拼出了表名条件：" + sql, !sql.contains("'" + TABLE + "'"));
            assertTrue(dbType + " 空表名时 SQL 以 AND/WHERE 结尾：" + sql,
                    !sql.trim().toUpperCase().endsWith(" WHERE") && !sql.trim().toUpperCase().endsWith(" AND"));
        }
    }

    /** Oracle 具体形态：WHERE 紧跟 user_tables，且不再出现 "ON ... AND t.table_name" 这种写法 */
    @Test
    public void oracle_tableNameFilter_isPlainWhere() {
        String sql = DbType.Oracle.getSqlDialect().getTableListSql(meta(DbType.Oracle), "FLEXSQL", TABLE);

        System.out.println("[Oracle meta] " + sql);

        assertTrue("Oracle 应使用 WHERE 过滤表名：" + sql, sql.contains("WHERE t.table_name = 'T_USER'"));
        assertEquals("Oracle 不应把表名条件拼在 JOIN 的 ON 里：" + sql,
                -1, sql.indexOf("t.table_name = t.table_name AND"));
    }
}
