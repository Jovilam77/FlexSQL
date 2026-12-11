package cn.vonce.sql.dialect;

import cn.vonce.sql.bean.Alter;
import cn.vonce.sql.bean.Common;
import cn.vonce.sql.bean.Table;
import cn.vonce.sql.constant.SqlConstant;
import cn.vonce.sql.enumerate.JdbcType;
import cn.vonce.sql.uitls.SqlBeanUtil;
import cn.vonce.sql.uitls.StringUtil;

import java.lang.reflect.Field;

/**
 * 方言抽象基类
 * <p>
 * 提供各方言实现共用的辅助方法，减少重复代码。
 * 子类需要实现 getType()、getTableListSql()、getColumnListSql()、alterTable()、
 * getSchemaSql()、getCreateSchemaSql()、getDropSchemaSql() 等方言特有方法。
 *
 * @param <T> 方言类型枚举
 * @author Jovi
 * @email imjovi@qq.com
 */
public abstract class AbstractDialect<T extends Enum<T>> implements SqlDialect<T> {

    @Override
    public JdbcType getJdbcType(Field field) {
        return JdbcType.getType(getType(field).name());
    }

    /**
     * 转义字符串字面量的内容（不含外层引号）。
     * <p>
     * 用于所有「值以字面量形式拼进 SQL」的位置：元数据查询
     * （{@code getTableListSql} / {@code getColumnListSql}）里的表名与 schema、
     * 以及 DDL / 注释语句里的 remarks。这些位置不能用绑定参数，只能转义。
     * </p>
     * <p>
     * 只处理单引号：{@code ''} 是 SQL 标准写法，MySQL / MariaDB 同样接受，
     * 因此对所有方言都成立。
     * </p>
     * <p>
     * 反斜杠按原样保留。在标准 SQL 方言里反斜杠本就是普通字符；在 MySQL 里它仍是
     * 字面量转义符，与本次修改前的行为一致（此前这些位置是裸拼，反斜杠同样会被 MySQL 解释），
     * 因此不构成行为变化。若将来需要让 MySQL 下的反斜杠也严格字面化，应另开一处
     * 带方言参数的转义方法，而不是改这里。
     * </p>
     *
     * @param value 原始字面量内容
     * @return 转义后的内容，入参为 null 时返回 null
     */
    protected static String escapeLiteral(String value) {
        return value == null ? null : value.replace("'", "''");
    }

    /**
     * 获取全名（schema.table 转义形式）
     *
     * @param common
     * @param table
     * @return
     */
    protected String getFullName(Common common, Table table) {
        String escape = SqlBeanUtil.getEscape(common);
        boolean toUpperCase = SqlBeanUtil.isToUpperCase(common);
        StringBuilder sql = new StringBuilder();
        if (StringUtil.isNotBlank(table.getSchema())) {
            sql.append(escape);
            sql.append(table.getSchema(toUpperCase));
            sql.append(escape);
            sql.append(SqlConstant.POINT);
        }
        sql.append(escape);
        sql.append(table.getName(toUpperCase));
        sql.append(escape);
        sql.append(SqlConstant.SPACES);
        return sql.toString();
    }

    /**
     * 更改字段名
     *
     * @param alter
     * @return
     */
    protected String changeColumn(Alter alter) {
        StringBuilder changeSql = new StringBuilder();
        changeSql.append(SqlConstant.ALTER_TABLE);
        changeSql.append(getFullName(alter, alter.getTable()));
        changeSql.append(SqlConstant.RENAME);
        changeSql.append(SqlConstant.COLUMN);
        changeSql.append(alter.getOldColumnName(SqlBeanUtil.isToUpperCase(alter)));
        changeSql.append(SqlConstant.TO);
        changeSql.append(alter.getColumnInfo().getName(SqlBeanUtil.isToUpperCase(alter)));
        return changeSql.toString();
    }

    @Override
    public String addRemarks(boolean isTable, Alter item, String escape) {
        StringBuilder remarksSql = new StringBuilder();
        remarksSql.append(SqlConstant.COMMENT);
        remarksSql.append(SqlConstant.ON);
        remarksSql.append(isTable ? SqlConstant.TABLE : SqlConstant.COLUMN);
        remarksSql.append(getFullName(item, item.getTable()));
        if (!isTable) {
            remarksSql.append(SqlConstant.POINT);
            remarksSql.append(escape);
            remarksSql.append(item.getColumnInfo().getName());
            remarksSql.append(escape);
        }
        remarksSql.append(SqlConstant.IS);
        remarksSql.append(SqlConstant.SINGLE_QUOTATION_MARK);
        // 备注以字面量形式拼进 SQL，含单引号时必须转义，否则生成非法 SQL
        remarksSql.append(StringUtil.isNotBlank(item.getColumnInfo().getRemarks()) ? escapeLiteral(item.getColumnInfo().getRemarks()) : "''");
        remarksSql.append(SqlConstant.SINGLE_QUOTATION_MARK);
        return remarksSql.toString();
    }
}
