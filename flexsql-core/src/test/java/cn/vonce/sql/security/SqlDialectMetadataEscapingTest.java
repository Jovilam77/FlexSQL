package cn.vonce.sql.security;

import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.dialect.SqlDialect;
import cn.vonce.sql.enumerate.DbType;
import org.junit.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 方言元数据查询（{@code getTableListSql} / {@code getColumnListSql}）的字面量转义验证。
 *
 * <p>这两个方法是 {@code SqlDialect} 的公开 API，表名/schema 以字符串字面量形式拼进 SQL。
 * 修复前直接拼接，传 {@code x' OR 1=1 --} 会闭合字面量并让 {@code OR 1=1} 生效，
 * 返回所有表的信息。</p>
 *
 * <p>验证分两层：字符串层断言转义形态（覆盖 10 个方言），真库层在 H2 / SQLite 上实际执行
 * （证明「转义后确实只匹配表名，不返回全表」）。</p>
 */
public class SqlDialectMetadataEscapingTest {

    private static final DbType[] DIALECTS = {
            DbType.MySQL, DbType.MariaDB, DbType.Postgresql, DbType.SQLite, DbType.H2,
            DbType.Hsql, DbType.Derby, DbType.Oracle, DbType.SQLServer, DbType.DB2
    };

    private static final String PAYLOAD = "x' OR 1=1 --";

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    /** 所有方言的表名/列名查询都必须把 payload 的单引号转成 '' */
    @Test
    public void tableNamePayload_isEscapedOnEveryDialect() {
        for (DbType dbType : DIALECTS) {
            SqlDialect dialect = dbType.getSqlDialect();
            SqlBeanMeta m = meta(dbType);

            String tableSql = dialect.getTableListSql(m, "PUBLIC", PAYLOAD);
            assertTrue(dbType + " 表名未转义：" + tableSql, tableSql.contains("'x'' OR 1=1 --'"));
            assertFalse(dbType + " 仍在用反斜杠转义：" + tableSql, tableSql.contains("x\\'"));

            String columnSql = dialect.getColumnListSql(m, "PUBLIC", PAYLOAD);
            assertTrue(dbType + " 列查询表名未转义：" + columnSql, columnSql.contains("'x'' OR 1=1 --'"));
            assertFalse(dbType + " 列查询仍在用反斜杠转义：" + columnSql, columnSql.contains("x\\'"));
        }
    }

    /** schema 同样是字面量，必须转义（PostgreSQL / SQLServer 有独立的 schema 分支） */
    @Test
    public void schemaPayload_isEscaped() {
        for (DbType dbType : new DbType[]{DbType.Postgresql, DbType.SQLServer, DbType.H2,
                DbType.Hsql, DbType.Derby, DbType.DB2, DbType.MySQL}) {
            SqlDialect dialect = dbType.getSqlDialect();
            String sql = dialect.getTableListSql(meta(dbType), PAYLOAD, null);
            assertTrue(dbType + " schema 未转义：" + sql, sql.contains("'x'' OR 1=1 --'"));
            assertFalse(dbType + " schema 仍在用反斜杠转义：" + sql, sql.contains("x\\'"));
        }
    }

    /** 正常表名不应被改动（避免「转义过度」把合法表名弄坏） */
    @Test
    public void normalTableName_isUntouched() {
        for (DbType dbType : DIALECTS) {
            String sql = dbType.getSqlDialect().getTableListSql(meta(dbType), "PUBLIC", "t_user");
            assertTrue(dbType + " 正常表名被改动：" + sql, sql.contains("'t_user'"));
        }
    }

    // ==================== 真库执行 ====================

    private static Connection h2() throws SQLException {
        // 注意：这里不能用 DATABASE_TO_UPPER=FALSE——H2 在该模式下解析不到 information_schema，
        // 是 H2 方言本身与改配置的兼容问题，与本次转义修复无关。
        Connection conn = DriverManager.getConnection(
                "jdbc:h2:mem:meta_h2;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = conn.createStatement()) {
            st.execute("DROP TABLE IF EXISTS T_USER");
            st.execute("CREATE TABLE T_USER (ID INT PRIMARY KEY, NAME VARCHAR(50))");
            st.execute("DROP TABLE IF EXISTS T_ORDER");
            st.execute("CREATE TABLE T_ORDER (ID INT PRIMARY KEY)");
        }
        return conn;
    }

    private static Connection sqlite() throws SQLException {
        Connection conn = DriverManager.getConnection("jdbc:sqlite::memory:");
        try (Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE t_user (id INTEGER PRIMARY KEY, name TEXT)");
            st.execute("CREATE TABLE t_order (id INTEGER PRIMARY KEY)");
        }
        return conn;
    }

    private static List<String> firstColumn(Connection conn, String sql) throws SQLException {
        List<String> list = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                list.add(rs.getString(1));
            }
        }
        return list;
    }

    @Test
    public void h2_tableList_payloadDoesNotDumpAllTables() throws Exception {
        try (Connection conn = h2()) {
            SqlDialect dialect = DbType.H2.getSqlDialect();
            SqlBeanMeta m = meta(DbType.H2);

            List<String> normal = firstColumn(conn, dialect.getTableListSql(m, "PUBLIC", "T_USER"));
            assertEquals("正常表名应查到 1 张表", 1, normal.size());

            String payloadSql = dialect.getTableListSql(m, "PUBLIC", PAYLOAD);
            List<String> injected = firstColumn(conn, payloadSql);
            System.out.println("[H2 meta] " + payloadSql + " → " + injected);
            assertEquals("payload 不应返回任何表（修复前会返回全部）", 0, injected.size());
        }
    }

    @Test
    public void sqlite_tableList_payloadDoesNotDumpAllTables() throws Exception {
        try (Connection conn = sqlite()) {
            SqlDialect dialect = DbType.SQLite.getSqlDialect();
            SqlBeanMeta m = meta(DbType.SQLite);

            assertEquals("正常表名应查到 1 张表", 1,
                    firstColumn(conn, dialect.getTableListSql(m, null, "t_user")).size());

            String payloadSql = dialect.getTableListSql(m, null, PAYLOAD);
            List<String> injected = firstColumn(conn, payloadSql);
            System.out.println("[SQLite meta] " + payloadSql + " → " + injected);
            assertEquals("payload 不应返回任何表（修复前会返回全部）", 0, injected.size());
        }
    }

    @Test
    public void sqlite_columnList_payloadIsNotExecuted() throws Exception {
        try (Connection conn = sqlite()) {
            SqlDialect dialect = DbType.SQLite.getSqlDialect();
            String payloadSql = dialect.getColumnListSql(meta(DbType.SQLite), null, PAYLOAD);
            System.out.println("[SQLite column] " + payloadSql);
            assertEquals("pragma 里的 payload 不应解析出任何列", 0,
                    firstColumn(conn, payloadSql).size());
        }
    }
}
