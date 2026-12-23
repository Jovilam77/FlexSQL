package cn.vonce.sql.bean;

import cn.vonce.sql.enumerate.SqlSort;
import java.io.Serializable;

/**
 * Order By
 */
public class Order extends Column implements Serializable {

    private static final long serialVersionUID = 1L;

    private Column column;
    private SqlSort sqlSort = SqlSort.ASC;

    /**
     * 是否为原生排序表达式（{@code orderByRaw}）：true 时不加列别名/引号、不做 toUpperCase，
     * 原样拼入 ORDER BY；由调用方自行保证表达式不含外部输入。
     */
    private boolean raw;

    public Order() {
        super();
    }

    public Order(String name, SqlSort sqlSort) {
        this("", name, sqlSort);
    }

    public Order(Column column, SqlSort sqlSort) {
        this.column = column;
        this.sqlSort = sqlSort;
    }

    public Order(String tableAlias, String name, SqlSort sqlSort) {
        column = new Column(tableAlias, name, "");
        this.sqlSort = sqlSort;
    }

    /**
     * 构造原生排序表达式（{@code orderByRaw}）
     *
     * @param rawSql   原生 SQL 排序片段（可自带 ASC/DESC）
     * @param sqlSort  排序方向；为 null 表示片段已自带方向，渲染时不再追加
     * @param raw      true 标记原生片段
     */
    public Order(String rawSql, SqlSort sqlSort, boolean raw) {
        this("", rawSql, sqlSort);
        this.raw = raw;
    }

    public boolean isRaw() {
        return raw;
    }

    public void setRaw(boolean raw) {
        this.raw = raw;
    }

    public Column getColumn() {
        return column;
    }

    public void setColumn(Column column) {
        this.column = column;
    }

    public SqlSort getSqlSort() {
        return sqlSort;
    }

    public void setSqlSort(SqlSort sqlSort) {
        this.sqlSort = sqlSort;
    }

    @Override
    public String toString() {
        return "Order{" +
                "sqlSort=" + sqlSort +
                '}';
    }
}
