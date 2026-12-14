package cn.vonce.sql.security;

import cn.vonce.sql.bean.Select;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.model.AcceptanceUser;
import cn.vonce.sql.provider.SqlBeanProvider;
import cn.vonce.sql.uitls.SqlBeanUtil;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 十字言转义矩阵：把每个方言对同一输入的处理结果摊开对比。
 * <p>
 * <b>为什么需要这个类</b>：本次验收在真实数据库上跑通了 MySQL、MariaDB、PostgreSQL、
 * H2、HSQLDB、Derby、SQLite 七个方言，但 SQLServer / Oracle / DB2 因运行环境限制
 * （容器镜像 3GB+、最低内存 2GB，验收机仅 1.8GB）无法落地真库。
 * </p>
 * <p>
 * 替代证据需要满足一个条件：<b>证明这三个方言的转义产出与已验证的方言逐字节相同</b>。
 * 转义结果是 SQL 字面量的唯一决定因素——只要产出的字节一样，数据库解析出来的语义就一样。
 * 因此本类断言「SQLServer / Oracle / DB2 的输出 == PostgreSQL 的输出」，
 * 而 PostgreSQL 已在真库上验证过（{@code SqlEmbeddedDbAcceptanceTest} 之外，
 * 另有 PG 13 容器实测）。
 * </p>
 * <p>
 * 这不能替代真库验证，但可以排除「转义规则写错」这一最可能的原因。
 * </p>
 */
public class SqlDialectEscapeMatrixTest {

    /** 非 MySQL 族：标准 SQL 引号规则 */
    private static final DbType[] STANDARD_SQL = {
            DbType.Postgresql, DbType.SQLite, DbType.H2, DbType.Hsql,
            DbType.Derby, DbType.Oracle, DbType.SQLServer, DbType.DB2
    };

    /** 未能在本次真库验收中落地的方言 */
    private static final DbType[] NOT_RUN_ON_REAL_DB = {
            DbType.Oracle, DbType.SQLServer, DbType.DB2
    };

    /** 已真库验证的标准 SQL 代表（PG 有独立容器实测） */
    private static final DbType VERIFIED_STANDARD = DbType.Postgresql;

    private static final String[] PAYLOADS = {
            "x' OR 1=1) --",
            "' OR '1'='1",
            "O'Reilly",
            "C:\\temp\\a",
            "a'b\\c'd",
            "'; DROP TABLE T_USER; --",
            "''",
            "'",
            "\\",
            "%",
            "_",
            "100%"
    };

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(true);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    /**
     * 值转义矩阵：打印每个方言的产出，并断言同一转义族内部逐字节一致。
     */
    @Test
    public void valueEscaping_matrixIsConsistentWithinFamily() {
        Map<String, String> mysqlFamily = new LinkedHashMap<>();
        Map<String, String> standardFamily = new LinkedHashMap<>();

        System.out.println("========== filterSQLInject 十字言矩阵 ==========");
        for (String payload : PAYLOADS) {
            System.out.println("payload = " + payload);
            for (DbType dbType : DbType.values()) {
                String escaped = SqlBeanUtil.filterSQLInject(payload, dbType);
                System.out.println("    " + pad(dbType.name()) + " -> " + escaped);
                if (dbType == DbType.MySQL || dbType == DbType.MariaDB) {
                    mysqlFamily.put(dbType + "|" + payload, escaped);
                } else {
                    standardFamily.put(dbType + "|" + payload, escaped);
                }
            }
        }

        // MySQL 族内部一致
        for (String payload : PAYLOADS) {
            String mysql = SqlBeanUtil.filterSQLInject(payload, DbType.MySQL);
            String mariadb = SqlBeanUtil.filterSQLInject(payload, DbType.MariaDB);
            assertEquals("MySQL 与 MariaDB 共用一个方言实现，结果必须逐字节相同：" + payload, mysql, mariadb);
        }

        // 标准 SQL 族内部一致
        for (String payload : PAYLOADS) {
            String baseline = SqlBeanUtil.filterSQLInject(payload, VERIFIED_STANDARD);
            for (DbType dbType : STANDARD_SQL) {
                assertEquals("标准 SQL 族内部必须逐字节一致（基线 " + VERIFIED_STANDARD + "）："
                                + dbType + " / " + payload,
                        baseline, SqlBeanUtil.filterSQLInject(payload, dbType));
            }
        }
    }

    /**
     * 核心传递性断言：未跑真库的三个方言，其转义产出必须与已验证的 PostgreSQL 完全相同。
     */
    @Test
    public void notRunDialects_produceIdenticalBytesAsVerifiedDialect() {
        for (String payload : PAYLOADS) {
            String verified = SqlBeanUtil.filterSQLInject(payload, VERIFIED_STANDARD);
            for (DbType dbType : NOT_RUN_ON_REAL_DB) {
                assertEquals("未跑真库的方言其转义字节必须与已验证方言一致，否则真库结论不能外推："
                                + dbType + " / " + payload,
                        verified, SqlBeanUtil.filterSQLInject(payload, dbType));
            }
        }
    }

    /**
     * LIKE 通配符转义矩阵：同样必须族内一致。
     */
    @Test
    public void likeWildcardEscaping_matrixIsConsistentWithinFamily() {
        System.out.println("========== filterLikeWildcard 十字言矩阵 ==========");
        for (String payload : new String[]{"%", "_", "100%", "a_b", "C:\\temp\\a", "O'Reilly"}) {
            System.out.println("payload = " + payload);
            for (DbType dbType : DbType.values()) {
                System.out.println("    " + pad(dbType.name()) + " -> "
                        + SqlBeanUtil.filterLikeWildcard(payload, dbType));
            }
        }
        for (String payload : new String[]{"%", "_", "100%", "a_b", "C:\\temp\\a", "O'Reilly"}) {
            // MySQL 族内部一致（反斜杠规则）
            assertEquals("LIKE 通配符转义在 MySQL 族内必须一致：" + payload,
                    SqlBeanUtil.filterLikeWildcard(payload, DbType.MySQL),
                    SqlBeanUtil.filterLikeWildcard(payload, DbType.MariaDB));
            // 标准 SQL 族内部一致（双写规则）
            String baseline = SqlBeanUtil.filterLikeWildcard(payload, VERIFIED_STANDARD);
            for (DbType dbType : STANDARD_SQL) {
                assertEquals("LIKE 通配符转义在标准 SQL 族内必须一致：" + dbType + " / " + payload,
                        baseline, SqlBeanUtil.filterLikeWildcard(payload, dbType));
            }
            // 未跑真库的三个方言同样必须与已验证方言一致
            for (DbType dbType : NOT_RUN_ON_REAL_DB) {
                assertEquals("未跑真库方言的 LIKE 转义必须与已验证方言一致：" + dbType + " / " + payload,
                        baseline, SqlBeanUtil.filterLikeWildcard(payload, dbType));
            }
        }
    }

    /**
     * 端到端矩阵：直接看完整 SQL 里注入 payload 的落点。
     * 断言标准 SQL 族生成的 SQL 里，payload 被双写后整体位于引号内，且不含反斜杠转义。
     */
    @Test
    public void generatedSql_payloadStaysInsideLiteral() {
        String payload = "x' OR 1=1) --";
        Map<DbType, String> sqlMap = new LinkedHashMap<>();
        for (DbType dbType : DbType.values()) {
            Select select = new Select();
            select.setBeanClass(AcceptanceUser.class);
            select.where().eq("NAME", payload);
            sqlMap.put(dbType, SqlBeanProvider.selectSql(meta(dbType), AcceptanceUser.class, null, select));
        }

        System.out.println("========== 完整 SQL 矩阵 ==========");
        sqlMap.forEach((dbType, sql) -> System.out.println("    " + pad(dbType.name()) + " -> " + sql));

        // MySQL 族：反斜杠转义，且没有双写
        for (DbType dbType : new DbType[]{DbType.MySQL, DbType.MariaDB}) {
            String sql = sqlMap.get(dbType);
            assertTrue(dbType + "：应使用反斜杠转义", sql.contains("x\\' OR 1=1) --"));
        }
        // 标准 SQL 族：双写，且不含反斜杠
        for (DbType dbType : STANDARD_SQL) {
            String sql = sqlMap.get(dbType);
            assertTrue(dbType + "：payload 应被双写后整体落在引号内", sql.contains("x'' OR 1=1) --"));
            assertTrue(dbType + "：不应出现反斜杠转义", !sql.contains("x\\'"));
        }

        // 三个未跑真库的方言，完整 SQL 也必须与已验证方言一致（除表别名等方言差异外，
        // 这里只比较抓取到的 WHERE 片段）
        String verifiedWhere = whereFragment(sqlMap.get(VERIFIED_STANDARD));
        for (DbType dbType : NOT_RUN_ON_REAL_DB) {
            assertEquals("WHERE 片段必须与已验证方言一致：" + dbType,
                    verifiedWhere, whereFragment(sqlMap.get(dbType)));
        }
    }

    private static String whereFragment(String sql) {
        int idx = sql.indexOf("WHERE");
        return idx < 0 ? sql : sql.substring(idx);
    }

    private static String pad(String name) {
        StringBuilder sb = new StringBuilder(name);
        while (sb.length() < 12) {
            sb.append(' ');
        }
        return sb.toString();
    }
}
