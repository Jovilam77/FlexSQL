package cn.vonce.sql.uitls;

import cn.vonce.sql.bean.Select;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * 转义规则的方言契约测试。
 * <p>
 * 把「哪种方言用哪种转义」这件事锁死在测试里，防止后续有人把
 * {@link SqlBeanUtil#filterSQLInject(String, DbType)} 又改回硬编码的 MySQL 规则。
 * </p>
 * <p>
 * 与 {@code SqlInjectionReproTest} 的分工：本类只断言字符串规则（快、纯逻辑），
 * 那个类负责真库验证（慢、证明规则确实生效）。
 * </p>
 */
public class SqlEscapingDialectTest {

    /** 采用标准 SQL 引号规则的方言：反斜杠是普通字符，单引号靠 '' 转义 */
    private static final DbType[] STANDARD_SQL = {
            DbType.Postgresql, DbType.SQLite, DbType.H2, DbType.Hsql,
            DbType.Derby, DbType.Oracle, DbType.SQLServer, DbType.DB2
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

    private static Select select(DbType dbType) {
        Select select = new Select();
        select.setSqlBeanMeta(meta(dbType));
        return select;
    }

    @Test
    public void standardSqlDialects_escapeQuoteByDoubling() {
        for (DbType dbType : STANDARD_SQL) {
            assertEquals(dbType + "：单引号必须转成两个单引号",
                    "x'' OR 1=1", SqlBeanUtil.filterSQLInject("x' OR 1=1", dbType));
        }
    }

    @Test
    public void standardSqlDialects_leaveBackslashAlone() {
        for (DbType dbType : STANDARD_SQL) {
            assertEquals(dbType + "：标准 SQL 里反斜杠是普通字符，不应被加倍",
                    "C:\\temp\\a", SqlBeanUtil.filterSQLInject("C:\\temp\\a", dbType));
        }
    }

    @Test
    public void standardSqlDialects_leaveDoubleQuoteAndControlsAlone() {
        for (DbType dbType : STANDARD_SQL) {
            assertEquals(dbType + "：双引号在 '...' 字面量内无需转义",
                    "a\"b", SqlBeanUtil.filterSQLInject("a\"b", dbType));
            assertEquals(dbType + "：换行在字面量内是合法字符，不应被改写成 \\n",
                    "a\nb", SqlBeanUtil.filterSQLInject("a\nb", dbType));
        }
    }

    @Test
    public void mysqlDialects_keepHistoricalBackslashRule() {
        for (DbType dbType : new DbType[]{DbType.MySQL, DbType.MariaDB}) {
            assertEquals(dbType + "：保持历史行为，单引号用反斜杠转义",
                    "x\\' OR 1=1", SqlBeanUtil.filterSQLInject("x' OR 1=1", dbType));
            assertEquals(dbType + "：反斜杠本身要加倍",
                    "C:\\\\temp", SqlBeanUtil.filterSQLInject("C:\\temp", dbType));
        }
    }

    @Test
    public void nullDbType_fallsBackToStandardSql() {
        assertEquals("方言未知时按标准 SQL 处理，宁可保守",
                "x''", SqlBeanUtil.filterSQLInject("x'", null));
    }

    @Test
    public void getSqlValue_standardSql_producesWholeLiteral() {
        // 关键断言：整个值必须被包成一个字面量，而不是被 payload 拆成两段
        assertEquals("'x'' OR 1=1) --'",
                SqlBeanUtil.getSqlValue(select(DbType.H2), "x' OR 1=1) --"));
        assertEquals("'O''Reilly'",
                SqlBeanUtil.getSqlValue(select(DbType.SQLite), "O'Reilly"));
        assertEquals("'C:\\temp'",
                SqlBeanUtil.getSqlValue(select(DbType.Postgresql), "C:\\temp"));
    }

    @Test
    public void getSqlValue_mysql_keepsBackslashEscape() {
        assertEquals("'x\\' OR 1=1'",
                SqlBeanUtil.getSqlValue(select(DbType.MySQL), "x' OR 1=1"));
    }

    @Test
    public void likeWildcard_escapesWildcardsOnEveryDialect() {
        for (DbType dbType : STANDARD_SQL) {
            assertEquals(dbType + "：% 与 _ 都要转义",
                    "50\\%\\_off", SqlBeanUtil.filterLikeWildcard("50%_off", dbType));
        }
        assertEquals("MySQL：先转义引号再转义通配符",
                "it\\'s\\%", SqlBeanUtil.filterLikeWildcard("it's%", DbType.MySQL));
    }

    @Test
    public void nullValue_isRenderedAsNullKeyword() {
        assertEquals("NULL", SqlBeanUtil.getSqlValue(select(DbType.H2), null));
    }
}
