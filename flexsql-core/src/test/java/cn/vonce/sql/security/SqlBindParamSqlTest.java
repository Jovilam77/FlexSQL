package cn.vonce.sql.security;

import cn.vonce.sql.bean.Insert;
import cn.vonce.sql.bean.Select;
import cn.vonce.sql.bean.Update;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.model.AcceptanceUser;
import cn.vonce.sql.model.OrderBean;
import cn.vonce.sql.model.TenantBean;
import cn.vonce.sql.provider.SqlBeanProvider;
import cn.vonce.sql.provider.TenantContextHolder;
import cn.vonce.sql.uitls.SqlBeanUtil;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 绑定参数（useBindParam）SQL 生成与参数顺序单元测试（不依赖数据库）。
 * <p>
 * 值进入 SQL 文本时只有 {@code ?}，真实值按 SQL 文本中占位符出现的顺序收集在
 * {@code bindParams} 列表中。占位符与参数的顺序一旦错位，执行时要么类型错、要么把值绑到别的列，
 * 所以这里逐条断言参数列表的内容与顺序；真实引擎执行结果由
 * {@link SqlBindParamEmbeddedAcceptanceTest} 覆盖。
 * </p>
 */
public class SqlBindParamSqlTest {

    private static final String PAYLOAD = "x' OR 1=1) --";

    @After
    public void tearDown() {
        TenantContextHolder.clearTenantId();
    }

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    private static SqlBeanMeta literalMeta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        config.setUseBindParam(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    /** 统计不在引号内的 ? 数量 */
    private static int placeholderCount(String sql) {
        int n = 0;
        char quote = 0;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    if (i + 1 < sql.length() && sql.charAt(i + 1) == quote) {
                        i++;
                    } else {
                        quote = 0;
                    }
                }
            } else if (c == '\'' || c == '"' || c == '`') {
                quote = c;
            } else if (c == '?') {
                n++;
            }
        }
        return n;
    }

    private static void assertOrdered(String sql, List<Object> params, Object... expected) {
        assertEquals("SQL 占位符数量应等于参数数量: " + sql, params.size(), placeholderCount(sql));
        assertEquals("绑定参数内容与顺序应符合 SQL 文本顺序: " + sql, Arrays.asList(expected), params);
    }

    // ==================== 默认开 / 显式关 ====================

    @Test
    public void postgresqlBoolean_rendersLiteralInsteadOfBinding() {
        // PG 的布尔字段建表类型是 BIT：JDBC 绑定 boolean 报 bit = boolean，绑 1/0 也不匹配，
        // Boolean 是常量无注入面，沿用字面量 '1'/'0'（对 BIT / BOOLEAN 列都兼容）
        Select pgSelect = new Select();
        pgSelect.setBeanClass(AcceptanceUser.class);
        pgSelect.where().eq("ROLE", Boolean.TRUE);
        List<Object> pgParams = new ArrayList<>();
        String pgSql = SqlBeanProvider.selectSql(meta(DbType.Postgresql), AcceptanceUser.class, null, pgSelect, pgParams);
        assertTrue("PG 布尔应渲染为字面量 '1': " + pgSql, pgSql.contains("'1'"));
        assertEquals("PG 布尔不应进入绑定参数", 0, pgParams.size());
        assertEquals("PG 布尔不应留下占位符: " + pgSql, 0, placeholderCount(pgSql));

        // 其他方言仍走绑定参数（MySQL 折算为 1）
        Select mysqlSelect = new Select();
        mysqlSelect.setBeanClass(AcceptanceUser.class);
        mysqlSelect.where().eq("ROLE", Boolean.TRUE);
        List<Object> mysqlParams = new ArrayList<>();
        String mysqlSql = SqlBeanProvider.selectSql(meta(DbType.MySQL), AcceptanceUser.class, null, mysqlSelect, mysqlParams);
        assertOrdered(mysqlSql, mysqlParams, 1);
    }

    @Test
    public void defaultConfig_rendersPlaceholdersAndCollectsParams() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.where().eq("NAME", PAYLOAD);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(DbType.Postgresql), AcceptanceUser.class, null, select, params);

        assertFalse("默认绑定模式：payload 不应出现在 SQL 文本中: " + sql, sql.contains(PAYLOAD));
        assertTrue("默认绑定模式：SQL 应包含占位符: " + sql, sql.contains("?"));
        assertOrdered(sql, params, PAYLOAD);
    }

    @Test
    public void bindDisabled_rendersEscapedLiteralWithoutParams() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.where().eq("NAME", PAYLOAD);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(literalMeta(DbType.Postgresql), AcceptanceUser.class, null, select, params);

        assertTrue("关闭绑定：应按标准 SQL 双写引号: " + sql, sql.contains("'x'' OR 1=1) --'"));
        assertTrue("关闭绑定：不应产生绑定参数", params.isEmpty());
    }

    @Test
    public void withoutBindParamsOut_literalModeKeepsBackwardCompatibility() {
        // 旧签名（无 bindParams 出参）拿不到参数，必须强制字面量渲染，否则会输出无人绑定的 ?
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.where().eq("NAME", "vicky");
        String sql = SqlBeanProvider.selectSql(meta(DbType.Postgresql), AcceptanceUser.class, null, select);

        assertTrue("旧签名应退回字面量: " + sql, sql.contains("'vicky'"));
        assertFalse("旧签名不应残留 ? 占位符: " + sql, sql.contains("?"));
    }

    // ==================== where 字符串 ====================

    @Test
    public void whereString_nullArg_becomesNullWithoutParam() {
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectBySql(meta(DbType.MySQL), AcceptanceUser.class, null, null,
                "NAME = ? AND ROLE = ?", new Object[]{null, "user"}, params);

        assertTrue("null 参数应渲染为 NULL: " + sql, sql.contains("NAME = NULL"));
        assertEquals("null 不占绑定参数，只剩 ROLE 的值", Arrays.<Object>asList("user"), params);
    }

    @Test
    public void whereString_arrayArg_expandsToMultiplePlaceholders() {
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectBySql(meta(DbType.MySQL), AcceptanceUser.class, null, null,
                "NAME IN (?) AND ROLE = ?", new Object[]{new Object[]{"a", "b"}, "user"}, params);

        assertTrue("数组参数应展开为 IN (?, ?): " + sql, sql.contains("IN (?, ?)"));
        assertOrdered(sql, params, "a", "b", "user");
    }

    // ==================== insert / update ====================

    @Test
    public void insertBean_paramsFollowColumnOrder() {
        AcceptanceUser user = new AcceptanceUser();
        user.setName("alice");
        user.setRole("user");
        user.setStatus(AcceptanceUser.Status.NORMAL);
        user.setAge(20);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.insertBeanSql(meta(DbType.MySQL), AcceptanceUser.class, user, params);

        assertFalse("值不应出现在 SQL 文本: " + sql, sql.contains("alice"));
        assertOrdered(sql, params, "alice", "user", 1, 20);
    }

    @Test
    public void updateByBeanId_paramsAreSetValuesThenId() {
        TenantBean bean = new TenantBean();
        bean.setName("new-name");
        bean.setId(7L);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.updateByBeanIdSql(meta(DbType.MySQL), TenantBean.class, bean, true, false, null, params);

        assertFalse("值不应出现在 SQL 文本: " + sql, sql.contains("new-name"));
        // 框架语义：SET 按字段顺序绑定 bean 非空字段（id 也会进 SET），WHERE 再绑定一次 id
        assertOrdered(sql, params, 7L, "new-name", 7L);
    }

    @Test
    public void updateBySql_paramsAreSetValuesThenWhereArgs() {
        AcceptanceUser bean = new AcceptanceUser();
        bean.setName("new");
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.updateBySql(meta(DbType.Postgresql), AcceptanceUser.class, bean, true, false, null, "role = ?", new Object[]{"bob"}, params);
        // SET 值在前、where 字符串参数在后
        assertOrdered(sql, params, "new", "bob");

        Update<AcceptanceUser> update2 = new Update<>();
        update2.setSqlBeanMeta(meta(DbType.Postgresql));
        update2.setTable(AcceptanceUser.class);
        update2.set("NAME", "x");
        update2.set("AGE", 21);
        List<Object> params2 = new ArrayList<>();
        String sql2 = SqlBeanProvider.updateSql(meta(DbType.Postgresql), AcceptanceUser.class, update2, true, params2);
        assertOrdered(sql2, params2, "x", 21);
    }

    // ==================== 嵌套 / 组合 ====================

    @Test
    public void existsSubquery_paramsInTextOrder() {
        SqlBeanMeta mysql = meta(DbType.MySQL);
        Select sub = new Select();
        sub.setSqlBeanMeta(mysql);
        sub.setBeanClass(TenantBean.class);
        sub.setTable(TenantBean.class);
        sub.where().eq(TenantBean::getTenantId, "t-abc");

        Select select = new Select();
        select.setSqlBeanMeta(mysql);
        select.setBeanClass(OrderBean.class);
        select.setTable(OrderBean.class);
        select.where().eq(OrderBean::getOrderNo, "k").and().exists(sub);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(mysql, OrderBean.class, null, select, params);

        assertTrue("外层条件应在子查询之前: " + sql, sql.indexOf("order_no") < sql.indexOf("t_tenant"));
        assertOrdered(sql, params, "k", "t-abc");
    }

    @Test
    public void inSubquery_paramsInTextOrder() {
        SqlBeanMeta mysql = meta(DbType.MySQL);
        Select sub = new Select();
        sub.setSqlBeanMeta(mysql);
        sub.setBeanClass(TenantBean.class);
        sub.setTable(TenantBean.class);
        sub.where().eq(TenantBean::getTenantId, "t-abc");

        Select select = new Select();
        select.setSqlBeanMeta(mysql);
        select.setBeanClass(OrderBean.class);
        select.setTable(OrderBean.class);
        select.where().in(OrderBean::getOrderNo, sub);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(mysql, OrderBean.class, null, select, params);

        assertOrdered(sql, params, "t-abc");
    }

    @Test
    public void unionBranches_paramsInBranchOrder() {
        SqlBeanMeta mysql = meta(DbType.MySQL);
        Select first = new Select();
        first.setSqlBeanMeta(mysql);
        first.setBeanClass(OrderBean.class);
        first.setTable(OrderBean.class);
        first.where().eq(OrderBean::getOrderNo, "a");

        Select second = new Select();
        second.setSqlBeanMeta(mysql);
        second.setBeanClass(OrderBean.class);
        second.setTable(OrderBean.class);
        second.where().eq(OrderBean::getOrderNo, "b");

        first.union(second);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(mysql, OrderBean.class, null, first, params);

        assertTrue("应生成 UNION: " + sql, sql.contains("UNION"));
        assertTrue("分支顺序应为 a 在前: " + sql, sql.indexOf("?") < sql.lastIndexOf("?"));
        assertOrdered(sql, params, "a", "b");
    }

    @Test
    public void columnSubquery_paramsPlacedBeforeWhere() {
        SqlBeanMeta mysql = meta(DbType.MySQL);
        Select sub = new Select();
        sub.setSqlBeanMeta(mysql);
        sub.setBeanClass(TenantBean.class);
        sub.setTable(TenantBean.class);
        sub.where().eq(TenantBean::getTenantId, "sub-tenant");

        Select main = new Select();
        main.setSqlBeanMeta(mysql);
        main.setBeanClass(OrderBean.class);
        main.setTable(OrderBean.class);
        main.column("id");
        main.column(sub, "subAlias");
        main.where().eq(OrderBean::getOrderNo, "outer");
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(mysql, OrderBean.class, null, main, params);

        // 列子查询出现在 SELECT 列表（WHERE 之前），其参数必须排在 WHERE 参数之前
        assertTrue("列子查询应在 WHERE 之前: " + sql, sql.indexOf("t_tenant") < sql.indexOf("WHERE"));
        assertOrdered(sql, params, "sub-tenant", "outer");
    }

    @Test
    public void joinTenantFilter_paramsInTextOrder() {
        TenantContextHolder.setTenantId("t-1");
        SqlBeanMeta mysql = meta(DbType.MySQL);
        Select select = new Select();
        select.setSqlBeanMeta(mysql);
        select.setBeanClass(OrderBean.class);
        select.setTable(OrderBean.class);
        select.where().eq(OrderBean::getOrderNo, "k");
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(mysql, OrderBean.class, null, select, params);

        int onIdx = sql.indexOf(" ON ");
        int whereIdx = sql.indexOf(" WHERE ");
        assertTrue("应包含 JOIN ON 与 WHERE: " + sql, onIdx > 0 && whereIdx > onIdx);
        // 文本顺序：ON 里的关联表租户参数 → WHERE 里的主表租户参数 / 显式条件
        assertEquals("JOIN+租户+显式条件共 3 个占位符: " + sql, 3, params.size());
        assertEquals("占位符数量应与参数一致", params.size(), placeholderCount(sql));
        // 三个值中必须恰有两个租户值（顺序由 SQL 文本决定，值相同），以及显式条件值
        int tenantCount = 0;
        for (Object p : params) {
            if ("t-1".equals(p)) {
                tenantCount++;
            }
        }
        assertEquals("应有两个租户条件参数（ON 与 WHERE 各一）: " + params, 2, tenantCount);
        assertTrue("应包含显式条件参数 k: " + params, params.contains("k"));
    }

    @Test
    public void selectColumnSubquery_doesNotLeakParamsAcrossRebuild() {
        SqlBeanMeta mysql = meta(DbType.MySQL);
        Select sub = new Select();
        sub.setSqlBeanMeta(mysql);
        sub.setBeanClass(TenantBean.class);
        sub.setTable(TenantBean.class);
        sub.where().eq(TenantBean::getTenantId, "s1");

        Select main = new Select();
        main.setSqlBeanMeta(mysql);
        main.setBeanClass(OrderBean.class);
        main.setTable(OrderBean.class);
        main.column(sub, "subAlias");

        List<Object> p1 = new ArrayList<>();
        SqlBeanProvider.selectSql(mysql, OrderBean.class, null, main, p1);
        List<Object> p2 = new ArrayList<>();
        SqlBeanProvider.selectSql(mysql, OrderBean.class, null, main, p2);

        assertEquals("重复构建应产出相同参数", p1, p2);
        assertEquals("重复构建参数不应累积", 1, p2.size());
    }

    @Test
    public void duplicateBuild_doesNotDuplicateBindParams() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.where().eq("NAME", "vicky");
        List<Object> p1 = new ArrayList<>();
        SqlBeanProvider.selectSql(meta(DbType.MySQL), AcceptanceUser.class, null, select, p1);
        List<Object> p2 = new ArrayList<>();
        SqlBeanProvider.selectSql(meta(DbType.MySQL), AcceptanceUser.class, null, select, p2);

        assertEquals(Arrays.<Object>asList("vicky"), p1);
        assertEquals("二次构建应清空上一次的参数", Arrays.<Object>asList("vicky"), p2);
    }

    @Test
    public void sqlFunArgs_stayLiteralInBindMode() {
        // INTERVAL ? DAY 之类部分方言不接受占位符，函数参数必须保持字面量渲染
        Select select = new Select();
        select.setSqlBeanMeta(meta(DbType.MySQL));
        String literal = SqlBeanUtil.getSqlFunction(select,
                cn.vonce.sql.define.SqlFun.date_format(cn.vonce.sql.define.SqlFun.now(), "%Y-%m-%d"));
        assertFalse("函数参数不应出现 ? 占位符: " + literal, literal.contains("?"));
    }
}
