package cn.vonce.sql.security;

import cn.vonce.sql.bean.Select;
import cn.vonce.sql.bean.Update;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.model.PlainUser;
import cn.vonce.sql.provider.SqlBeanProvider;
import org.junit.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 多方言真库执行验证。
 *
 * <p>目的不是再证明一次「有漏洞」，而是证明修复后<b>每个方言生成的 SQL 都能被真正执行</b>，
 * 且 payload 被当成普通数据存储/比较——即转义规则改对了，没有把 SQL 改坏。</p>
 *
 * <p><b>关于「模拟」</b>：本机没有 PostgreSQL / Oracle / SQL Server / DB2 / Derby / HSQLDB 服务端，
 * 但 H2 提供官方的兼容模式（{@code MODE=PostgreSQL} 等），用于验证这些方言生成的 SQL
 * 在对应语法环境下可解析、语义正确。字符串字面量的引号规则在 H2 的兼容模式中仍遵循
 * 标准 SQL（即反斜杠不是转义符），这与上述数据库一致，因此可以覆盖本次修复的核心路径。</p>
 *
 * <p><b>MySQL 不在其中</b>：H2 即使 {@code MODE=MySQL} 也不启用反斜杠转义，
 * 拿它验证 MySQL 的 {@code \'} 会得到假阴性。MySQL 分支的正确性由
 * {@link SqlStandardLiteralTest#mysqlDialects_roundTripUnderMySqlGrammar} 按 MySQL 词法规则校验，
 * 且其输出与 1.7.2 逐字节一致（见 {@code mysqlDialects_outputIsByteIdenticalToLegacy}）。</p>
 */
public class SqlInjectionMultiDialectTest {

    private static final String PAYLOAD_EQ = "x' OR 1=1) --";
    private static final String PAYLOAD_UPDATE = "x', role = upper(role) --";

    /** 一个待验证的「方言 + JDBC 环境」组合 */
    private static final class Target {
        final String label;
        final DbType dbType;
        final String url;

        Target(String label, DbType dbType, String url) {
            this.label = label;
            this.dbType = dbType;
            this.url = url;
        }
    }

    private static List<Target> targets() {
        List<Target> list = new ArrayList<>();
        list.add(new Target("H2", DbType.H2, "jdbc:h2:mem:md_h2;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE"));
        list.add(new Target("PostgreSQL(H2 MODE=PostgreSQL)", DbType.Postgresql,
                "jdbc:h2:mem:md_pg;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE"));
        list.add(new Target("Oracle(H2 MODE=Oracle)", DbType.Oracle,
                "jdbc:h2:mem:md_ora;MODE=Oracle;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE"));
        list.add(new Target("SQLServer(H2 MODE=MSSQLServer)", DbType.SQLServer,
                "jdbc:h2:mem:md_ms;MODE=MSSQLServer;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE"));
        list.add(new Target("DB2(H2 MODE=DB2)", DbType.DB2,
                "jdbc:h2:mem:md_db2;MODE=DB2;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE"));
        list.add(new Target("Derby(H2 MODE=Derby)", DbType.Derby,
                "jdbc:h2:mem:md_derby;MODE=Derby;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE"));
        list.add(new Target("HSQLDB(H2 MODE=HSQLDB)", DbType.Hsql,
                "jdbc:h2:mem:md_hsql;MODE=HSQLDB;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE"));
        // flexsql-android 硬编码 DbType.SQLite（DatabaseHelper:64 / SqlBeanServiceImpl:46），
        // SQL 全部由 core 生成、以 db.rawQuery(sql, null) 执行，因此这条用例同时覆盖 Android 模块。
        list.add(new Target("SQLite(flexsql-android 同路径)", DbType.SQLite, "jdbc:sqlite::memory:"));
        return list;
    }

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    private static Connection open(Target target) throws SQLException {
        Connection conn = DriverManager.getConnection(target.url, "sa", "");
        try (Statement st = conn.createStatement()) {
            // 同一个测试类里有多个用例复用同名内存库（DB_CLOSE_DELAY=-1），先清掉
            st.execute("DROP TABLE IF EXISTS \"t_user\"");
            st.execute("CREATE TABLE \"t_user\" (\"id\" INT PRIMARY KEY, \"name\" VARCHAR(200), \"role\" VARCHAR(50))");
            st.execute("INSERT INTO \"t_user\" (\"id\", \"name\", \"role\") VALUES (1, 'alice', 'user')");
            st.execute("INSERT INTO \"t_user\" (\"id\", \"name\", \"role\") VALUES (2, 'bob', 'user')");
            st.execute("INSERT INTO \"t_user\" (\"id\", \"name\", \"role\") VALUES (3, 'carol', 'user')");
            // 用于验证 LIKE 通配符转义是否真的生效
            st.execute("INSERT INTO \"t_user\" (\"id\", \"name\", \"role\") VALUES (4, '50%_off', 'user')");
            st.execute("INSERT INTO \"t_user\" (\"id\", \"name\", \"role\") VALUES (5, '50XXoff', 'user')");
            st.execute("INSERT INTO \"t_user\" (\"id\", \"name\", \"role\") VALUES (6, 'C:\\temp\\a', 'user')");
        }
        return conn;
    }

    private static int count(Connection conn, String sql) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            int n = 0;
            while (rs.next()) {
                n++;
            }
            return n;
        }
    }

    private static List<Integer> ids(Connection conn, String sql) throws SQLException {
        List<Integer> list = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                list.add(rs.getInt("id"));
            }
        }
        return list;
    }

    private static String nameOf(Connection conn, int id) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT \"name\" FROM \"t_user\" WHERE \"id\" = " + id)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private static void exec(Connection conn, String sql) throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    private static Map<Integer, String> roles(Connection conn) throws SQLException {
        Map<Integer, String> map = new LinkedHashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT \"id\", \"role\" FROM \"t_user\" ORDER BY \"id\"")) {
            while (rs.next()) {
                map.put(rs.getInt(1), rs.getString(2));
            }
        }
        return map;
    }

    @Test
    public void allDialects_injectionIsBlockedAndDataIsIntact() throws Exception {
        List<String> failures = new ArrayList<>();
        for (Target target : targets()) {
            try (Connection conn = open(target)) {
                SqlBeanMeta m = meta(target.dbType);

                // 1) eq(payload) 必须 0 行
                Select eq = new Select();
                eq.setBeanClass(PlainUser.class);
                eq.where().eq("name", PAYLOAD_EQ);
                String eqSql = SqlBeanProvider.selectSql(m, PlainUser.class, null, eq);
                int eqCount = count(conn, eqSql);
                System.out.println("[" + target.label + "] eq → " + eqCount + " 行 | " + eqSql);
                if (eqCount != 0) {
                    failures.add(target.label + " eq(payload) 返回 " + eqCount + " 行（应为 0）：" + eqSql);
                }

                // 2) where("name = ?", payload) 必须 0 行
                String whereSql = SqlBeanProvider.selectBySql(m, PlainUser.class, null, null, "name = ?", PAYLOAD_EQ);
                int whereCount = count(conn, whereSql);
                System.out.println("[" + target.label + "] where ? → " + whereCount + " 行");
                if (whereCount != 0) {
                    failures.add(target.label + " where(\"... ?\") 返回 " + whereCount + " 行（应为 0）：" + whereSql);
                }

                // 3) update.set(payload) 只能改 1 行，且 payload 必须原样存进去
                Update<PlainUser> update = new Update<>();
                update.setBeanClass(PlainUser.class);
                update.set("name", PAYLOAD_UPDATE);
                update.where().eq("id", 2);
                String updateSql = SqlBeanProvider.updateSql(m, PlainUser.class, update, false);
                exec(conn, updateSql);
                Map<Integer, String> roles = roles(conn);
                String stored = nameOf(conn, 2);
                System.out.println("[" + target.label + "] update → roles=" + roles + " | name(2)=" + stored);
                if (!PAYLOAD_UPDATE.equals(stored)) {
                    failures.add(target.label + " payload 未原样存储，实际 name=" + stored + "：" + updateSql);
                }
                for (int id : new int[]{1, 3, 4, 5, 6}) {
                    if (!"user".equals(roles.get(id))) {
                        failures.add(target.label + " 单行更新改写了 id=" + id + "，role=" + roles.get(id) + "：" + updateSql);
                    }
                }

                // 4) 合法值（含单引号 / 反斜杠）必须原样写入
                Update<PlainUser> q = new Update<>();
                q.setBeanClass(PlainUser.class);
                q.set("name", "O'Reilly");
                q.where().eq("id", 1);
                exec(conn, SqlBeanProvider.updateSql(m, PlainUser.class, q, false));
                if (!"O'Reilly".equals(nameOf(conn, 1))) {
                    failures.add(target.label + " 含单引号的值写入后不一致，实际=" + nameOf(conn, 1));
                }

                Update<PlainUser> bs = new Update<>();
                bs.setBeanClass(PlainUser.class);
                bs.set("name", "C:\\temp\\a");
                bs.where().eq("id", 3);
                exec(conn, SqlBeanProvider.updateSql(m, PlainUser.class, bs, false));
                if (!"C:\\temp\\a".equals(nameOf(conn, 3))) {
                    failures.add(target.label + " 含反斜杠的值写入后不一致，实际=" + nameOf(conn, 3));
                }

                // 5) LIKE 通配符必须按字面量匹配：50%_off 只应命中 id=4，不应命中 50XXoff(id=5)
                Select like = new Select();
                like.setBeanClass(PlainUser.class);
                like.where().like("name", "50%_off");
                String likeSql = SqlBeanProvider.selectSql(m, PlainUser.class, null, like);
                List<Integer> likeIds = ids(conn, likeSql);
                System.out.println("[" + target.label + "] like 50%_off → ids=" + likeIds + " | " + likeSql);
                if (!likeIds.contains(4) || likeIds.contains(5)) {
                    failures.add(target.label + " LIKE 通配符转义失效，命中=" + likeIds + "：" + likeSql);
                }

                // 6) LIKE 里含反斜杠的搜索必须能命中原始值
                Select likeBs = new Select();
                likeBs.setBeanClass(PlainUser.class);
                likeBs.where().like("name", "C:\\temp\\a");
                String likeBsSql = SqlBeanProvider.selectSql(m, PlainUser.class, null, likeBs);
                List<Integer> likeBsIds = ids(conn, likeBsSql);
                System.out.println("[" + target.label + "] like C:\\temp\\a → ids=" + likeBsIds);
                if (!likeBsIds.contains(3)) {
                    failures.add(target.label + " 含反斜杠的 LIKE 搜索未命中原始值，命中=" + likeBsIds + "：" + likeBsSql);
                }
            }
        }
        assertTrue("以下方言存在问题：\n  - " + String.join("\n  - ", failures), failures.isEmpty());
    }

    /** 确保每条用例都真的执行了（避免「0 个方言跑过」也算绿） */
    @Test
    public void allTargetsAreReachable() throws Exception {
        for (Target target : targets()) {
            try (Connection conn = open(target)) {
                assertEquals(target.label + " 建表后应有 6 行", 6, count(conn, "SELECT \"id\" FROM \"t_user\""));
            }
        }
    }
}
