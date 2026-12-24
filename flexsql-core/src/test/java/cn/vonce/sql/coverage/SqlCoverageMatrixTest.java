package cn.vonce.sql.coverage;

import cn.vonce.sql.bean.Cte;
import cn.vonce.sql.bean.Delete;
import cn.vonce.sql.bean.Insert;
import cn.vonce.sql.bean.Paging;
import cn.vonce.sql.bean.Select;
import cn.vonce.sql.bean.Update;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.define.SqlFun;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.enumerate.IdType;
import cn.vonce.sql.enumerate.TimeUnit;
import cn.vonce.sql.helper.Cond;
import cn.vonce.sql.helper.Wrapper;
import cn.vonce.sql.model.AcceptanceUser;
import cn.vonce.sql.model.Essay;
import cn.vonce.sql.model.LogicallyBean;
import cn.vonce.sql.provider.SqlBeanProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 全 SQL 类型跨方言覆盖矩阵（10 个 DbType）：查询条件、分组聚合、JOIN、子查询、UNION、CTE、
 * 窗口函数、分页、插入、更新、删除、逻辑删除、DDL / 元数据查询。
 * <p>
 * 每一个构建结果都校验：非 null；绑定模式下引号外的 {@code ?} 数量等于 bindParams 数量；
 * 测试 payload 不进入 SQL 文本（值只作为绑定参数）。
 * </p>
 */
@RunWith(Parameterized.class)
public class SqlCoverageMatrixTest {

    private static final String PAYLOAD = "x' OR 1=1) --";
    private static final String PAYLOAD2 = "O'Brien\\x%_";

    @Parameterized.Parameters(name = "{0}")
    public static Collection<Object[]> data() {
        List<Object[]> list = new ArrayList<>();
        for (DbType dbType : DbType.values()) {
            list.add(new Object[]{dbType});
        }
        return list;
    }

    private final DbType dbType;

    public SqlCoverageMatrixTest(DbType dbType) {
        this.dbType = dbType;
    }

    private SqlBeanMeta meta() {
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

    private void assertBuilt(String label, String sql, List<Object> params) {
        assertNotNull(label + " 应生成 SQL", sql);
        assertEquals(label + " 占位符数量应等于绑定参数数量，sql=" + sql,
                placeholderCount(sql), params.size());
        assertFalse(label + " payload 不应进入 SQL 文本，sql=" + sql, sql.contains(PAYLOAD));
        assertFalse(label + " payload2 不应进入 SQL 文本，sql=" + sql, sql.contains(PAYLOAD2));
    }

    private static AcceptanceUser user(String name, int age) {
        AcceptanceUser u = new AcceptanceUser();
        u.setName(name);
        u.setRole("user");
        u.setStatus(AcceptanceUser.Status.NORMAL);
        u.setAge(age);
        return u;
    }

    // ==================== 查询：操作符与嵌套 ====================

    @Test
    public void where_allOperators() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.where()
                .eq(AcceptanceUser::getName, PAYLOAD)
                .and().notEq(AcceptanceUser::getName, "bob")
                .and().lt(AcceptanceUser::getAge, 30)
                .and().ltEq(AcceptanceUser::getAge, 30)
                .and().gt(AcceptanceUser::getAge, 10)
                .and().gtEq(AcceptanceUser::getAge, 18)
                .and().like(AcceptanceUser::getName, "%" + PAYLOAD + "%")
                .and().likeL(AcceptanceUser::getName, "a%")
                .and().likeR(AcceptanceUser::getName, "%a")
                .and().notLike(AcceptanceUser::getName, "%" + PAYLOAD + "%")
                .and().notLikeL(AcceptanceUser::getName, "z%")
                .and().notLikeR(AcceptanceUser::getName, "%z")
                .and().isNull(AcceptanceUser::getRole)
                .and().isNotNull(AcceptanceUser::getStatus)
                .and().in(AcceptanceUser::getAge, Arrays.asList(18, 20))
                .and().notIn(AcceptanceUser::getRole, Arrays.asList("x", "y"))
                .and().between(AcceptanceUser::getAge, 1, 99)
                .and().eq(AcceptanceUser::getStatus, AcceptanceUser.Status.NORMAL)
                .back();
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("where全操作符", sql, params);
        assertTrue("应包含 BETWEEN: " + sql, sql.toUpperCase().contains("BETWEEN"));
        assertTrue("应包含 IN: " + sql, sql.toUpperCase().contains(" IN "));
        assertTrue("应包含 IS NULL: " + sql, sql.toUpperCase().contains("IS NULL"));
        assertTrue("应包含 IS NOT NULL: " + sql, sql.toUpperCase().contains("IS NOT NULL"));
    }

    @Test
    public void where_nestedWrapperAndCond() {
        Wrapper nested = Wrapper.where(Cond.like(AcceptanceUser::getName, "%" + PAYLOAD + "%"))
                .or(Cond.eq(AcceptanceUser::getRole, PAYLOAD2));
        Wrapper wrapper = Wrapper.where(Cond.gt(AcceptanceUser::getAge, 18))
                .and(Cond.in(AcceptanceUser::getAge, new Object[]{18, 20}))
                .and(nested)
                .or(Cond.isNull(AcceptanceUser::getRole));
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.where(wrapper);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("嵌套Wrapper", sql, params);
        assertTrue("应包含 OR 组合: " + sql, sql.toUpperCase().contains(" OR "));
        assertTrue("应包含括号分组: " + sql, sql.contains("("));
    }

    @Test
    public void where_stringPlaceholderArgs() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.where("NAME = ? AND AGE > ?", PAYLOAD, 18);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("字符串where参数", sql, params);
        assertEquals(2, params.size());
    }

    // ==================== 查询：分组 / 聚合 / 排序 / 分页 / 去重 ====================

    @Test
    public void groupByHavingAggregateAndOrder() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.column(AcceptanceUser::getRole)
                .column(SqlFun.count(AcceptanceUser::getId), "cnt")
                .column(SqlFun.sum(AcceptanceUser::getAge), "totalAge")
                .column(SqlFun.avg(AcceptanceUser::getAge), "avgAge")
                .column(SqlFun.max(AcceptanceUser::getAge), "maxAge")
                .column(SqlFun.min(AcceptanceUser::getAge), "minAge");
        select.where().eq(AcceptanceUser::getStatus, 1);
        select.groupBy(AcceptanceUser::getRole);
        select.having().gt("cnt", 0);
        select.orderByDesc("cnt").orderByAsc(AcceptanceUser::getRole);
        select.page(0, 10);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("分组聚合", sql, params);
        String up = sql.toUpperCase();
        assertTrue("应包含 GROUP BY: " + sql, up.contains("GROUP BY"));
        assertTrue("应包含 HAVING: " + sql, up.contains("HAVING"));
        assertTrue("应包含 ORDER BY: " + sql, up.contains("ORDER BY"));
        assertTrue("应包含 COUNT: " + sql, up.contains("COUNT("));
    }

    @Test
    public void distinctAndPaging() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.distinct(true);
        select.column(AcceptanceUser::getRole);
        select.where().eq(AcceptanceUser::getName, PAYLOAD);
        select.orderByAsc(AcceptanceUser::getAge);
        select.page(1, 20, false);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("distinct+分页", sql, params);
        assertTrue("应包含 DISTINCT: " + sql, sql.toUpperCase().contains("DISTINCT"));
    }

    @Test
    public void pagingByProviderAndConditional() {
        List<Object> p1 = new ArrayList<>();
        String sql1 = SqlBeanProvider.selectBySql(meta(), AcceptanceUser.class, null,
                new Paging(0, 10, false), "NAME = ? AND AGE > ?", new Object[]{PAYLOAD, 18}, p1);
        assertBuilt("selectBySql+paging", sql1, p1);
        assertEquals(2, p1.size());

        List<Object> p2 = new ArrayList<>();
        String sql2 = SqlBeanProvider.selectAllSql(meta(), AcceptanceUser.class, null, new Paging(1, 5, false), p2);
        assertBuilt("selectAllSql+paging", sql2, p2);

        List<Object> p3 = new ArrayList<>();
        String sql3 = SqlBeanProvider.countBySql(meta(), AcceptanceUser.class, "ROLE = ?", new Object[]{PAYLOAD}, p3);
        assertBuilt("countBySql", sql3, p3);
        assertTrue("count SQL: " + sql3, sql3.toUpperCase().contains("COUNT"));

        List<Object> p4 = new ArrayList<>();
        String sql4 = SqlBeanProvider.selectByIdsSql(meta(), AcceptanceUser.class, null, new Object[]{1L, 2L, 3L}, p4);
        assertBuilt("selectByIdsSql", sql4, p4);
        assertEquals("3 个 id 应产生 3 个参数", 3, p4.size());

        List<Object> p5 = new ArrayList<>();
        String sql5 = SqlBeanProvider.selectByIdSql(meta(), AcceptanceUser.class, null, 7L, p5);
        assertBuilt("selectByIdSql", sql5, p5);
    }

    // ==================== 查询：JOIN ====================

    @Test
    public void joins_innerLeftRightFull() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.column(AcceptanceUser::getName).column("b", "NAME", "b_name");
        select.innerJoin("T_USER", "b").on().eq("b", "AGE", PAYLOAD);
        select.leftJoin("T_USER", "c").on().eq("c", "AGE", PAYLOAD2);
        select.rightJoin("T_USER", "d").on().eq("d", "AGE", 18);
        select.fullJoin("T_USER", "e").on().eq("e", "AGE", 20);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("四种JOIN", sql, params);
        String up = sql.toUpperCase();
        assertTrue("INNER JOIN: " + sql, up.contains("INNER JOIN"));
        assertTrue("LEFT JOIN: " + sql, up.contains("LEFT JOIN"));
        assertTrue("RIGHT JOIN: " + sql, up.contains("RIGHT JOIN"));
        assertTrue("FULL JOIN: " + sql, up.contains("FULL JOIN"));
        assertEquals("4 个 ON 条件值应产生 4 个参数", 4, params.size());
    }

    // ==================== 查询：子查询 ====================

    private Select subUser(String role) {
        Select sub = new Select();
        sub.setSqlBeanMeta(meta());
        sub.setBeanClass(AcceptanceUser.class);
        sub.setTable(AcceptanceUser.class);
        sub.column(AcceptanceUser::getAge);
        sub.where().eq(AcceptanceUser::getRole, role);
        return sub;
    }

    @Test
    public void subQueries_inExistsScalarColumnAndNestedCondition() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.column(AcceptanceUser::getName);
        select.column(subUser(PAYLOAD2), "maxAge");
        select.where()
                .in(AcceptanceUser::getAge, subUser(PAYLOAD))
                .and().exists(subUser(PAYLOAD))
                .and().eq("ROLE", subUser(PAYLOAD))
                .and().notExists("SELECT 1 FROM T_USER X WHERE X.ID = " + "T_USER.ID")
                .back();
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("子查询组合", sql, params);
        String up = sql.toUpperCase();
        assertTrue("EXISTS: " + sql, up.contains("EXISTS"));
        assertTrue("NOT EXISTS: " + sql, up.contains("NOT EXISTS"));
        assertTrue("IN 子查询: " + sql, up.contains(" IN (SELECT"));
    }

    @Test
    public void countWithSelect() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        select.where().eq(AcceptanceUser::getRole, PAYLOAD);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.countSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("countSql(Select)", sql, params);
        assertTrue("count 应生成 COUNT(*): " + sql, sql.toUpperCase().contains("COUNT"));
    }

    // ==================== 查询：UNION / CTE / 窗口函数 ====================

    @Test
    public void unionAndUnionAll() {
        Select main = new Select();
        main.setBeanClass(AcceptanceUser.class);
        main.setTable(AcceptanceUser.class);
        main.column(AcceptanceUser::getName);
        main.where().eq(AcceptanceUser::getRole, PAYLOAD);

        Select second = new Select();
        second.setSqlBeanMeta(meta());
        second.setBeanClass(AcceptanceUser.class);
        second.setTable(AcceptanceUser.class);
        second.column(AcceptanceUser::getName);
        second.where().eq(AcceptanceUser::getRole, PAYLOAD2);

        Select third = new Select();
        third.setSqlBeanMeta(meta());
        third.setBeanClass(AcceptanceUser.class);
        third.setTable(AcceptanceUser.class);
        third.column(AcceptanceUser::getName);
        third.where().eq(AcceptanceUser::getAge, 18);

        main.union(second).unionAll(third).orderByAsc("NAME");
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, main, params);
        assertBuilt("UNION+UNION ALL", sql, params);
        assertTrue("UNION: " + sql, sql.contains("UNION"));
        assertTrue("UNION ALL: " + sql, sql.contains("UNION ALL"));
        assertEquals("三个分支 3 个参数", 3, params.size());
    }

    @Test
    public void commonTableExpression_andRecursive() {
        Select cteQuery = new Select();
        cteQuery.setSqlBeanMeta(meta());
        cteQuery.setBeanClass(AcceptanceUser.class);
        cteQuery.setTable(AcceptanceUser.class);
        cteQuery.column(AcceptanceUser::getId);
        cteQuery.where().eq(AcceptanceUser::getRole, PAYLOAD);
        Cte cte = new Cte("recent", cteQuery);

        Select main = new Select();
        main.setBeanClass(AcceptanceUser.class);
        main.setTable("T_USER");
        main.column("ID");
        main.with(cte);
        main.where().gt("ID", 0);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, main, params);
        assertBuilt("CTE", sql, params);
        assertTrue("WITH 子句: " + sql, sql.toUpperCase().contains("WITH"));
        assertEquals("CTE + 外层 where 共 2 个参数", 2, params.size());

        // 递归 CTE：anchor noFrom UNION ALL recursive
        Select anchor = new Select();
        anchor.setSqlBeanMeta(meta());
        anchor.columnRaw("1 AS n");
        anchor.noFrom();
        Select recursive = new Select();
        recursive.setSqlBeanMeta(meta());
        recursive.columnRaw("n + 1");
        recursive.setTable("counter");
        recursive.where().lt("n", 5);
        Select counter = anchor.unionAll(recursive);

        Select recMain = new Select();
        recMain.setBeanClass(AcceptanceUser.class);
        recMain.setTable("counter");
        recMain.column("n");
        recMain.recursive();
        recMain.with("counter", counter);
        List<Object> recParams = new ArrayList<>();
        String recSql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, recMain, recParams);
        assertBuilt("递归CTE", recSql, recParams);
        if (dbType.getSqlDialect().useRecursiveKeyword()) {
            assertTrue("WITH RECURSIVE: " + recSql, recSql.toUpperCase().contains("RECURSIVE"));
        } else {
            // Oracle / SQL Server / DB2 的递归 CTE 不写 RECURSIVE 关键字
            assertTrue("WITH: " + recSql, recSql.toUpperCase().contains("WITH "));
            assertFalse("不应写 RECURSIVE: " + recSql, recSql.toUpperCase().contains("RECURSIVE"));
        }
    }

    @Test
    public void windowFunctions_andSqlFun() {
        Select select = new Select();
        select.setBeanClass(AcceptanceUser.class);
        // 窗口函数 / 业务函数按方言支持能力添加（不支持时 checkDialect 返回原因）
        if (SqlFun.rowNumber().checkDialect(meta()) == null) {
            select.column(SqlFun.rowNumber().over().partitionBy("ROLE").orderByDesc("AGE"), "rn");
        }
        if (SqlFun.sum(new cn.vonce.sql.bean.Column("AGE")).over().partitionBy("ROLE").checkDialect(meta()) == null) {
            select.column(SqlFun.sum(new cn.vonce.sql.bean.Column("AGE")).over().partitionBy("ROLE"), "sumAge");
        }
        if (SqlFun.rank().over().orderByDesc("AGE").checkDialect(meta()) == null) {
            select.column(SqlFun.rank().over().orderByDesc("AGE"), "rk");
        }
        if (SqlFun.now().checkDialect(meta()) == null) {
            select.column(SqlFun.now(), "nowTime");
        }
        if (SqlFun.upper(AcceptanceUser::getName).checkDialect(meta()) == null) {
            select.column(SqlFun.upper(AcceptanceUser::getName), "upperName");
        }
        if (SqlFun.lower(AcceptanceUser::getName).checkDialect(meta()) == null) {
            select.column(SqlFun.lower(AcceptanceUser::getName), "lowerName");
        }
        if (SqlFun.concat("a", "b").checkDialect(meta()) == null) {
            select.column(SqlFun.concat("a", "b"), "cat");
        }
        if (SqlFun.length(AcceptanceUser::getName).checkDialect(meta()) == null) {
            select.column(SqlFun.length(AcceptanceUser::getName), "len");
        }
        if (SqlFun.year("2024-01-01").checkDialect(meta()) == null) {
            select.column(SqlFun.year("2024-01-01"), "yr");
        }
        if (SqlFun.month("2024-01-01").checkDialect(meta()) == null) {
            select.column(SqlFun.month("2024-01-01"), "mo");
        }
        if (SqlFun.day("2024-01-01").checkDialect(meta()) == null) {
            select.column(SqlFun.day("2024-01-01"), "dy");
        }
        if (SqlFun.substring(AcceptanceUser::getName, 1, 3).checkDialect(meta()) == null) {
            select.column(SqlFun.substring(AcceptanceUser::getName, 1, 3), "sub");
        }
        // 通用聚合函数全方言可用
        select.column(SqlFun.count(AcceptanceUser::getId), "cnt")
                .column(SqlFun.max(AcceptanceUser::getAge), "maxAge")
                .column(SqlFun.min(AcceptanceUser::getAge), "minAge");
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), AcceptanceUser.class, null, select, params);
        assertBuilt("窗口函数+SqlFun", sql, params);
        assertTrue("应包含聚合 COUNT: " + sql, sql.toUpperCase().contains("COUNT("));
        assertTrue("应包含聚合 MAX: " + sql, sql.toUpperCase().contains("MAX("));
        if (SqlFun.rowNumber().checkDialect(meta()) == null) {
            assertTrue("OVER: " + sql, sql.toUpperCase().contains("OVER"));
            assertTrue("PARTITION BY: " + sql, sql.toUpperCase().contains("PARTITION BY"));
        }
    }

    // ==================== 插入 / 更新 / 删除 ====================

    @Test
    public void insertBeanSingleAndBatchAndInsertSpec() {
        AcceptanceUser single = user(PAYLOAD, 20);
        List<Object> p1 = new ArrayList<>();
        String sql1 = SqlBeanProvider.insertBeanSql(meta(), AcceptanceUser.class, single, p1);
        assertBuilt("insertBean 单条", sql1, p1);
        assertTrue("应包含 VALUES: " + sql1, sql1.toUpperCase().contains("VALUES"));

        List<Object> p2 = new ArrayList<>();
        String sql2 = SqlBeanProvider.insertBeanSql(meta(), AcceptanceUser.class,
                Arrays.asList(user(PAYLOAD, 20), user(PAYLOAD2, 21)), p2);
        assertBuilt("insertBean 批量", sql2, p2);
        assertEquals("2 条记录 = 8 个绑定值", 8, p2.size());

        Insert<AcceptanceUser> insert = new Insert<AcceptanceUser>()
                .column(AcceptanceUser::getName, AcceptanceUser::getAge)
                .values(PAYLOAD, 18);
        List<Object> p3 = new ArrayList<>();
        String sql3 = SqlBeanProvider.insertSql(meta(), AcceptanceUser.class, insert, p3);
        assertBuilt("Insert 指定列", sql3, p3);
        assertEquals(2, p3.size());
    }

    @Test
    public void updateVariants() {
        AcceptanceUser bean = new AcceptanceUser();
        bean.setName(PAYLOAD);
        bean.setAge(30);
        bean.setId(7);

        List<Object> p1 = new ArrayList<>();
        String s1 = SqlBeanProvider.updateByIdSql(meta(), AcceptanceUser.class, bean, 7, true, false, null, p1);
        assertBuilt("updateByIdSql", s1, p1);
        assertTrue("WHERE: " + s1, s1.toUpperCase().contains("WHERE"));

        List<Object> p2 = new ArrayList<>();
        String s2 = SqlBeanProvider.updateByBeanIdSql(meta(), AcceptanceUser.class, bean, true, false, null, p2);
        assertBuilt("updateByBeanIdSql", s2, p2);

        List<Object> p3 = new ArrayList<>();
        String s3 = SqlBeanProvider.updateBySql(meta(), AcceptanceUser.class, bean, true, false, null,
                "ROLE = ?", new Object[]{PAYLOAD2}, p3);
        assertBuilt("updateBySql", s3, p3);
        assertEquals("SET 值 + where 值", 4, p3.size());

        List<Object> p4 = new ArrayList<>();
        String s4 = SqlBeanProvider.updateByBeanSql(meta(), AcceptanceUser.class, bean, true, false, "id = ${id}", null, p4);
        assertBuilt("updateByBeanSql ${}", s4, p4);
        assertTrue("${id} 应被替换: " + s4, !s4.contains("${"));

        // 过滤列 + 乐观锁字段（LogicallyBean 有 @SqlVersion）
        LogicallyBean lb = new LogicallyBean();
        lb.setId(5L);
        lb.setName(PAYLOAD);
        lb.setVersion(3);
        List<Object> p5 = new ArrayList<>();
        String s5 = SqlBeanProvider.updateByIdSql(meta(), LogicallyBean.class, lb, 5L, true, true,
                new cn.vonce.sql.bean.Column[]{new cn.vonce.sql.bean.Column("deleted")}, p5);
        assertBuilt("updateById 乐观锁+过滤列", s5, p5);
        assertTrue("SQL 含 version: " + s5, s5.toLowerCase().contains("version"));
        assertFalse("过滤列不应进 SET: " + s5, s5.toLowerCase().contains("deleted ="));

        // Update 对象：setAdd / setSub / filterFields
        Update<AcceptanceUser> update = new Update<>();
        update.setTable(AcceptanceUser.class);
        update.set("NAME", PAYLOAD);
        update.setAdd("AGE", new cn.vonce.sql.bean.Column("AGE"), 1);
        update.setSub("AGE", new cn.vonce.sql.bean.Column("AGE"), 2);
        update.where().eq(AcceptanceUser::getRole, PAYLOAD2).back();
        List<Object> p6 = new ArrayList<>();
        String s6 = SqlBeanProvider.updateSql(meta(), AcceptanceUser.class, update, false, p6);
        assertBuilt("Update set/setAdd/setSub", s6, p6);
        String up = s6.toUpperCase();
        assertTrue("SET: " + s6, up.contains("SET"));
        assertTrue("ADD: " + s6, up.contains("+"));
        assertTrue("SUB: " + s6, up.contains("-"));
    }

    @Test
    public void deleteVariants() {
        List<Object> p1 = new ArrayList<>();
        String s1 = SqlBeanProvider.deleteByIdSql(meta(), AcceptanceUser.class, PAYLOAD, p1);
        assertBuilt("deleteByIdSql", s1, p1);

        List<Object> p2 = new ArrayList<>();
        String s2 = SqlBeanProvider.deleteBySql(meta(), AcceptanceUser.class, "NAME = ?", new Object[]{PAYLOAD}, p2);
        assertBuilt("deleteBySql", s2, p2);

        Delete delete = new Delete();
        delete.setTable(AcceptanceUser.class);
        delete.where().eq(AcceptanceUser::getAge, 18).or().eq(AcceptanceUser::getRole, PAYLOAD).back();
        List<Object> p3 = new ArrayList<>();
        String s3 = SqlBeanProvider.deleteSql(meta(), AcceptanceUser.class, delete, false, p3);
        assertBuilt("delete(Delete)", s3, p3);
        assertTrue("DELETE FROM: " + s3, s3.toUpperCase().contains("DELETE"));

        List<Object> p4 = new ArrayList<>();
        String s4 = SqlBeanProvider.logicallyDeleteByIdSql(meta(), LogicallyBean.class, 5L, p4);
        assertBuilt("logicallyDeleteById", s4, p4);
        assertTrue("逻辑删除应为 UPDATE: " + s4, s4.toUpperCase().startsWith("UPDATE"));

        List<Object> p5 = new ArrayList<>();
        String s5 = SqlBeanProvider.logicallyDeleteBySql(meta(), LogicallyBean.class, Wrapper.where(Cond.eq(LogicallyBean::getName, PAYLOAD)), p5);
        assertBuilt("logicallyDeleteBy(wrapper)", s5, p5);
        assertTrue("逻辑删除过滤已删除记录: " + s5, s5.toLowerCase().contains("deleted"));
    }

    // ==================== DDL / 元数据 ====================

    @Test
    public void ddlAndMetadata() {
        String create = SqlBeanProvider.createTableSql(meta(), AcceptanceUser.class);
        assertNotNull("createTableSql: " + dbType, create);
        assertTrue("CREATE TABLE: " + create, create.toUpperCase().contains("CREATE TABLE"));

        String drop = SqlBeanProvider.dropTableSql(meta(), AcceptanceUser.class);
        assertNotNull("dropTableSql: " + dbType, drop);
        assertTrue("DROP TABLE: " + drop, drop.toUpperCase().contains("DROP TABLE"));

        String tables = SqlBeanProvider.selectTableListSql(meta(), null, "T_USER");
        assertNotNull("selectTableListSql: " + dbType, tables);

        String columns = SqlBeanProvider.selectColumnListSql(meta(), null, "T_USER");
        assertNotNull("selectColumnListSql: " + dbType, columns);

        String schema = SqlBeanProvider.databaseSql(meta(), "test_schema");
        if (schema != null) {
            assertFalse("schema payload 不应进入 SQL", schema.contains(PAYLOAD));
        }
        String createSchema = SqlBeanProvider.createSchemaSql(meta(), "test_schema");
        if (createSchema != null) {
            assertTrue("CREATE SCHEMA: " + createSchema, createSchema.toUpperCase().contains("SCHEMA"));
        }
        String dropSchema = SqlBeanProvider.dropSchemaSql(meta(), "test_schema");
        if (dropSchema != null) {
            assertTrue("DROP SCHEMA: " + dropSchema, dropSchema.toUpperCase().contains("SCHEMA"));
        }
        String alterRemarks = SqlBeanProvider.alterRemarksSql(meta(), AcceptanceUser.class, "备注");
        if (alterRemarks != null) {
            assertFalse("备注内容经转义后应出现在注释语句中: " + alterRemarks, alterRemarks.isEmpty());
            assertFalse("备注 SQL 不应含 payload: " + alterRemarks, alterRemarks.contains(PAYLOAD));
        }
    }

    // ==================== 逻辑删除 / 多租户自动条件 ====================

    @Test
    public void logicallyDeletedAutoFilter() {
        Select select = new Select();
        select.setBeanClass(LogicallyBean.class);
        select.where().eq(LogicallyBean::getName, PAYLOAD);
        List<Object> params = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql(meta(), LogicallyBean.class, null, select, params);
        assertBuilt("逻辑删除过滤", sql, params);
        assertTrue("查询应自动追加 deleted 过滤: " + sql, sql.toLowerCase().contains("deleted"));
    }
}
