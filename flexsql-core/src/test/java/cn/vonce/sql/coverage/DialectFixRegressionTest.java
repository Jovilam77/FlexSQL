package cn.vonce.sql.coverage;

import cn.vonce.sql.bean.Select;
import cn.vonce.sql.define.SqlEnum;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.define.SqlFun;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.model.AcceptanceUser;
import cn.vonce.sql.model.JsonMetaBean;
import cn.vonce.sql.provider.SqlBeanProvider;
import cn.vonce.sql.uitls.SqlBeanUtil;
import org.junit.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 真库全量 SQL 验收中暴露缺陷的回归测试：
 * <ul>
 *     <li>Oracle / DB2 的 noFrom 占位表（DUAL / SYSIBM.SYSDUMMY1）</li>
 *     <li>PostgreSQL @SqlJSON 列类型与 CAST(? AS json) 绑定</li>
 *     <li>SQL Server length() → LEN() 渲染与年份版本归一化</li>
 *     <li>DB2 元数据查询（syscat.tables / syscat.columns）</li>
 *     <li>MariaDB 驱动识别与版本解析</li>
 *     <li>Number 类型枚举匹配（Oracle BigDecimal 等）</li>
 *     <li>DB2 / H2 窗口函数支持矩阵</li>
 * </ul>
 */
public class DialectFixRegressionTest {

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(true);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    private static int placeholderCount(String sql) {
        int n = 0;
        char quote = 0;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '\'' || c == '"' || c == '`') {
                quote = c;
            } else if (c == '?') {
                n++;
            }
        }
        return n;
    }

    @Test
    public void noFrom_placeholderTable_forOracleAndDb2() {
        Select select = new Select();
        select.setSqlBeanMeta(meta(DbType.Oracle));
        select.columnRaw("1 AS n");
        select.noFrom();
        List<Object> params = new ArrayList<>();
        String oracleSql = SqlBeanProvider.selectSql(meta(DbType.Oracle), AcceptanceUser.class, null, select, params);
        assertNotNull(oracleSql);
        assertTrue("Oracle noFrom 应补 FROM DUAL: " + oracleSql, oracleSql.toUpperCase().contains(" FROM DUAL"));
        assertTrue(params.isEmpty());

        Select db2Select = new Select();
        db2Select.setSqlBeanMeta(meta(DbType.DB2));
        db2Select.columnRaw("1 AS n");
        db2Select.noFrom();
        List<Object> db2Params = new ArrayList<>();
        String db2Sql = SqlBeanProvider.selectSql(meta(DbType.DB2), AcceptanceUser.class, null, db2Select, db2Params);
        assertNotNull(db2Sql);
        assertTrue("DB2 noFrom 应补 FROM SYSIBM.SYSDUMMY1: " + db2Sql,
                db2Sql.toUpperCase().contains(" FROM SYSIBM.SYSDUMMY1"));
        assertTrue(db2Params.isEmpty());

        // 其他方言保持省略 FROM
        Select mysqlSelect = new Select();
        mysqlSelect.setSqlBeanMeta(meta(DbType.MySQL));
        mysqlSelect.columnRaw("1 AS n");
        mysqlSelect.noFrom();
        String mysqlSql = SqlBeanProvider.selectSql(meta(DbType.MySQL), AcceptanceUser.class, null, mysqlSelect, new ArrayList<>());
        assertNotNull(mysqlSql);
        assertFalse("MySQL noFrom 不应补 FROM: " + mysqlSql, mysqlSql.toUpperCase().contains(" FROM "));
    }

    @Test
    public void postgresJsonColumnTypeAndBindCast() {
        SqlBeanMeta pgMeta = meta(DbType.Postgresql);
        String create = SqlBeanProvider.createTableSql(pgMeta, JsonMetaBean.class);
        assertNotNull(create);
        assertTrue("PG @SqlJSON 列应为 json 类型: " + create, create.toLowerCase().contains("json"));
        assertFalse("PG @SqlJSON 列不应建为 bytea: " + create, create.toLowerCase().contains("bytea"));

        JsonMetaBean bean = new JsonMetaBean();
        bean.setName("json-bean");
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("tag", "tech");
        metadata.put("views", 7);
        bean.setMetadata(metadata);

        List<Object> params = new ArrayList<>();
        String insert = SqlBeanProvider.insertBeanSql(pgMeta, JsonMetaBean.class, bean, params);
        assertNotNull(insert);
        assertTrue("PG JSON 列写入应显式 CAST: " + insert, insert.contains("CAST(? AS json)"));
        assertEquals("占位符数量应等于绑定参数数量", placeholderCount(insert), params.size());

        List<Object> updateParams = new ArrayList<>();
        String update = SqlBeanProvider.updateByIdSql(pgMeta, JsonMetaBean.class, bean, 1, true, false, null, updateParams);
        assertNotNull(update);
        assertTrue("PG JSON 列更新应显式 CAST: " + update, update.contains("CAST(? AS json)"));
        assertEquals("占位符数量应等于绑定参数数量", placeholderCount(update), updateParams.size());
    }

    @Test
    public void sqlServer_lengthRenderedAsLen() {
        Select select = new Select();
        select.setSqlBeanMeta(meta(DbType.SQLServer));
        select.setBeanClass(AcceptanceUser.class);
        select.column(SqlFun.length(AcceptanceUser::getName), "nameLen");
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(DbType.SQLServer), AcceptanceUser.class, null, select, params);
        assertNotNull(sql);
        assertTrue("SQLServer length 应渲染为 LEN: " + sql, sql.toLowerCase().contains("len("));
        assertFalse("SQLServer 不应出现 LENGTH( 函数: " + sql, sql.toLowerCase().contains("length("));
    }

    @Test
    public void db2MetadataQueriesUseSyscat() {
        SqlBeanMeta db2Meta = meta(DbType.DB2);
        String tables = SqlBeanProvider.selectTableListSql(db2Meta, null, "T_USER");
        assertNotNull(tables);
        assertTrue("DB2 表列表应查 syscat.tables: " + tables, tables.toLowerCase().contains("syscat.tables"));
        assertFalse("DB2 不应再查不存在的 user_tab_columns: " + tables.toLowerCase(),
                tables.toLowerCase().contains("user_tab"));

        String columns = SqlBeanProvider.selectColumnListSql(db2Meta, "MYSCHEMA", "T_USER");
        assertNotNull(columns);
        assertTrue("DB2 列信息应查 syscat.columns: " + columns, columns.toLowerCase().contains("syscat.columns"));
        assertTrue("DB2 列查询应带 schema 过滤: " + columns, columns.contains("MYSCHEMA"));
        assertTrue("DB2 列查询应带表名过滤: " + columns, columns.contains("T_USER"));
        assertFalse("DB2 列查询不应使用 Oracle 视图: " + columns.toLowerCase(),
                columns.toLowerCase().contains("user_tab") || columns.toLowerCase().contains("user_cons"));
    }

    @Test
    public void mariadbRecognizedFromProductVersion() {
        assertEquals(DbType.MariaDB, DbType.getDbType("MySQL", "5.5.5-10.6.28-MariaDB-ubu2204"));
        assertEquals(DbType.MySQL, DbType.getDbType("MySQL", "5.7.44"));
        assertEquals(DbType.MariaDB, DbType.getDbType("MariaDB", "10.6.28"));
        assertEquals(DbType.MariaDB, DbType.getDbType("mysql", "5.5.5-10.11.6-MariaDB"));
        assertEquals(DbType.MySQL, DbType.getDbType("MySQL", null));
    }

    @Test
    public void matchNumericEnumAcrossDriverTypes() throws Exception {
        Field statusField = AcceptanceUser.class.getDeclaredField("status");
        SqlEnum<?> fromBigDecimal = SqlBeanUtil.matchEnum(statusField, new BigDecimal("1"));
        assertNotNull("Oracle NUMBER 返回 BigDecimal 应匹配枚举", fromBigDecimal);
        assertEquals("NORMAL", fromBigDecimal.toString());
        SqlEnum<?> fromInteger = SqlBeanUtil.matchEnum(statusField, 0);
        assertNotNull(fromInteger);
        assertEquals("DISABLE", fromInteger.toString());
        SqlEnum<?> fromLong = SqlBeanUtil.matchEnum(statusField, 1L);
        assertNotNull(fromLong);
        assertEquals("NORMAL", fromLong.toString());
        assertEquals("未知编码不应误匹配", null, SqlBeanUtil.matchEnum(statusField, 9));
        assertNull(SqlBeanUtil.matchEnum(statusField, "not-a-number"));
    }

    @Test
    public void windowFunctionsSupportDb2H2AndSqlServerEngineVersion() {
        SqlFun rn = SqlFun.rowNumber();
        // H2 2.x / DB2 9.7+ 支持
        SqlBeanMeta h2Meta = meta(DbType.H2);
        h2Meta.setDatabaseMajorVersion(2);
        h2Meta.setDatabaseMinorVersion(1);
        assertNull("H2 2.x 应支持窗口函数", rn.checkDialect(h2Meta));

        SqlBeanMeta db2Meta = meta(DbType.DB2);
        db2Meta.setDatabaseMajorVersion(11);
        db2Meta.setDatabaseMinorVersion(5);
        assertNull("DB2 11.5 应支持窗口函数", rn.checkDialect(db2Meta));

        // SQL Server JDBC 返回引擎主版本 15（2019），应归一化为年份后放行
        SqlBeanMeta ssMeta = meta(DbType.SQLServer);
        ssMeta.setDatabaseMajorVersion(15);
        ssMeta.setDatabaseMinorVersion(0);
        assertNull("SQL Server 引擎主版本 15（2019）应支持窗口函数", rn.checkDialect(ssMeta));

        // HSQL 2.3.6 实际不支持，仍应跳过
        SqlBeanMeta hsqlMeta = meta(DbType.Hsql);
        hsqlMeta.setDatabaseMajorVersion(2);
        hsqlMeta.setDatabaseMinorVersion(3);
        assertNotNull("HSQL 2.3 不支持窗口函数", rn.checkDialect(hsqlMeta));
    }
}
