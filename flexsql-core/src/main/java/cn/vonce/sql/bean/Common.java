package cn.vonce.sql.bean;

import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.uitls.SqlBeanUtil;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 公共信息
 *
 * @author Jovi
 * @version 1.0
 * @email imjovi@qq.com
 * @date 2017年8月18日上午9:00:19
 */
public class Common implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 实体类class
     */
    private Class<?> beanClass;
    /**
     * 数据库相关配置
     */
    private SqlBeanMeta sqlBeanMeta = null;
    /**
     * 表信息
     */
    private Table table = new Table();
    /**
     * 绑定参数（{@code useBindParam} 开启时）：值渲染为 {@code ?} 占位符，真实值按在 SQL 中出现的
     * 文本顺序依次收集到这里，由执行层作为 JDBC 绑定参数传入（PreparedStatement），不再拼进 SQL 文本。
     * <p>
     * 每次构建 SQL 时由构建入口（{@code SqlHelper.buildXxxSql}）清空后重新填充，
     * 因此同一对象可反复构建，也可被分页等场景复用。
     * </p>
     */
    private transient List<Object> bindParams;

    /**
     * 绑定模式覆盖（null = 按 {@link cn.vonce.sql.config.SqlBeanConfig#getUseBindParam()}；
     * TRUE/FALSE = 本次构建强制绑定 / 强制字面量）。
     * <p>
     * 供 {@code SqlBeanProvider} 的旧签名（无参数出参，无法取得绑定参数）强制退回字面量模式使用，
     * 子查询 / UNION / CTE 会继承父级的覆盖值。
     * </p>
     */
    private transient Boolean bindMode;

    public Boolean getBindMode() {
        return bindMode;
    }

    public void setBindMode(Boolean bindMode) {
        this.bindMode = bindMode;
    }

    /**
     * 获取绑定参数列表（可变，按需惰性创建）
     *
     * @return 绑定参数列表，永不为 null
     */
    public List<Object> getBindParams() {
        if (bindParams == null) {
            bindParams = new ArrayList<Object>();
        }
        return bindParams;
    }

    /**
     * 清空绑定参数（每次构建 SQL 前调用）
     */
    public void clearBindParams() {
        if (bindParams != null) {
            bindParams.clear();
        }
    }

    /**
     * 获取绑定参数数组（不可变视图从此处生成，便于直接交给 JDBC）
     *
     * @return 绑定参数数组，无参数时为空数组
     */
    public Object[] getBindParamArray() {
        if (bindParams == null || bindParams.isEmpty()) {
            return new Object[0];
        }
        return bindParams.toArray();
    }

    /**
     * 获取只读绑定参数列表
     *
     * @return 不可变列表
     */
    public List<Object> getBindParamsView() {
        if (bindParams == null || bindParams.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(bindParams);
    }

    public Class<?> getBeanClass() {
        return beanClass;
    }

    public void setBeanClass(Class<?> beanClass) {
        this.beanClass = beanClass;
    }

    public SqlBeanMeta getSqlBeanMeta() {
        return sqlBeanMeta;
    }

    public void setSqlBeanMeta(SqlBeanMeta sqlBeanMeta) {
        this.sqlBeanMeta = sqlBeanMeta;
    }

    /**
     * 获取table
     *
     * @return
     */
    public Table getTable() {
        return table;
    }

    /**
     * 设置table
     *
     * @param name
     */
    public void setTable(String name) {
        SqlBeanUtil.checkSqlIdentifier(name, "表名");
        this.table.setName(name);
        this.table.setAlias(name);
    }

    /**
     * 设置table
     *
     * @param name
     * @param aliasName
     */
    public void setTable(String name, String aliasName) {
        SqlBeanUtil.checkSqlIdentifier(name, "表名");
        if (aliasName != null && !aliasName.isEmpty()) {
            SqlBeanUtil.checkSqlIdentifier(aliasName, "表别名");
        }
        this.table.setName(name);
        this.table.setAlias(aliasName);
    }

    /**
     * 设置table
     *
     * @param name
     * @param aliasName
     */
    public void setTable(String schema, String name, String aliasName) {
        if (schema != null && !schema.isEmpty()) {
            SqlBeanUtil.checkSqlIdentifier(schema, "Schema 名");
        }
        SqlBeanUtil.checkSqlIdentifier(name, "表名");
        if (aliasName != null && !aliasName.isEmpty()) {
            SqlBeanUtil.checkSqlIdentifier(aliasName, "表别名");
        }
        this.table.setSchema(schema);
        this.table.setName(name);
        this.table.setAlias(aliasName);
    }

    /**
     * 设置table
     *
     * @param table
     */
    public void setTable(Table table) {
        if (table != null) {
            if (table.getSchema() != null && !table.getSchema().isEmpty()) {
                SqlBeanUtil.checkSqlIdentifier(table.getSchema(), "Schema 名");
            }
            if (table.getName() != null && !table.getName().isEmpty()) {
                SqlBeanUtil.checkSqlIdentifier(table.getName(), "表名");
            }
            if (table.getAlias() != null && !table.getAlias().isEmpty()) {
                SqlBeanUtil.checkSqlIdentifier(table.getAlias(), "表别名");
            }
        }
        this.table = table;
    }

    /**
     * 设置table sql 内容
     *
     * @param clazz 表对应的实体类
     */
    public void setTable(Class<?> clazz) {
        this.table = SqlBeanUtil.getTable(clazz);
        this.beanClass = clazz;
    }

}
