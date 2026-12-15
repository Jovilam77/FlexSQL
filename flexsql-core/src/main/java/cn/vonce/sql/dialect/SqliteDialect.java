package cn.vonce.sql.dialect;

import cn.vonce.sql.annotation.SqlJSON;
import cn.vonce.sql.annotation.SqlTable;
import cn.vonce.sql.bean.*;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.constant.SqlConstant;
import cn.vonce.sql.enumerate.AlterType;
import cn.vonce.sql.enumerate.JavaMapSqliteType;
import cn.vonce.sql.enumerate.LockType;
import cn.vonce.sql.exception.SqlBeanException;
import cn.vonce.sql.helper.SqlHelper;
import cn.vonce.sql.uitls.DateUtil;
import cn.vonce.sql.uitls.SqlBeanUtil;
import cn.vonce.sql.uitls.StringUtil;

import java.lang.reflect.Field;
import java.util.*;
import java.util.logging.Logger;

/**
 * Sqlite方言
 *
 * @author Jovi
 * @email imjovi@qq.com
 * @date 2024/4/16 10:24
 */
public class SqliteDialect extends AbstractDialect<JavaMapSqliteType> {

    private static final Logger logger = Logger.getLogger(SqliteDialect.class.getName());

    @Override
    public JavaMapSqliteType getType(Field field) {
        Class<?> clazz = SqlBeanUtil.getEntityClassFieldType(field);
        for (JavaMapSqliteType javaType : JavaMapSqliteType.values()) {
            for (Class<?> thisClazz : javaType.getClasses()) {
                if (thisClazz == clazz) {
                    return javaType;
                }
            }
        }
        SqlJSON sqlJSON = field.getAnnotation(SqlJSON.class);
        if (sqlJSON != null) {
            return JavaMapSqliteType.TEXT;
        }
        throw new SqlBeanException(field.getDeclaringClass().getName() + "，实体类不支持此字段类型：" + clazz.getSimpleName());
    }

    @Override
    public String getTableListSql(SqlBeanMeta sqlBeanMeta, String schema, String tableName) {
        StringBuilder sql = new StringBuilder();
        sql.append("SELECT name ");
        sql.append("FROM sqlite_master ");
        sql.append("WHERE type='table'");
        if (StringUtil.isNotEmpty(tableName)) {
            sql.append(" AND name = '" + escapeLiteral(tableName) + "'");
        }
        return sql.toString();
    }

    @Override
    public String getColumnListSql(SqlBeanMeta sqlBeanMeta, String schema, String tableName) {
        StringBuilder sql = new StringBuilder();
        sql.append("pragma table_info('");
        sql.append(escapeLiteral(tableName));
        sql.append("')");
        return sql.toString();
    }

    @Override
    public List<String> alterTable(List<Alter> alterList) {
        List<String> sqlList = new ArrayList<>();
        SqlBeanMeta sqlBeanMeta = alterList.get(0).getSqlBeanMeta();
        Table table = alterList.get(0).getTable();
        Class<?> beanClass = alterList.get(0).getBeanClass();
        SqlTable sqlTable = beanClass.getAnnotation(SqlTable.class);
        //备份表
        String oldTableName = SqlConstant.UNDERLINE + table.getName() + SqlConstant.UNDERLINE + "old" + SqlConstant.UNDERLINE + DateUtil.dateToString(new Date(), "yyyyMMddHHmmss");
        StringBuilder alterTableSql = new StringBuilder();
        alterTableSql.append(SqlConstant.ALTER_TABLE);
        alterTableSql.append(SqlConstant.DOUBLE_ESCAPE_CHARACTER);
        alterTableSql.append(table.getName());
        alterTableSql.append(SqlConstant.DOUBLE_ESCAPE_CHARACTER);
        alterTableSql.append(SqlConstant.SPACES);
        alterTableSql.append(SqlConstant.RENAME_TO);
        alterTableSql.append(SqlConstant.DOUBLE_ESCAPE_CHARACTER);
        alterTableSql.append(oldTableName);
        alterTableSql.append(SqlConstant.DOUBLE_ESCAPE_CHARACTER);
        sqlList.add(alterTableSql.toString());
        //创建表
        Create create = new Create();
        create.setSqlBeanMeta(sqlBeanMeta);
        create.setBeanClass(beanClass);
        create.setTable(beanClass);
        sqlList.add(SqlHelper.buildCreateSql(create));
        //复制表数据
        Map<String, Alter> alterMap = new HashMap<>();
        for (Alter alter : alterList) {
            alterMap.put(alter.getColumnInfo().getName(), alter);
        }
        List<Column> columnList = new ArrayList<>();
        List<Column> targetColumnList = new ArrayList<>();
        List<Field> fieldList = SqlBeanUtil.getBeanAllField(beanClass);
        for (Field field : fieldList) {
            if (SqlBeanUtil.isIgnore(field)) {
                continue;
            }
            String targetColumnName;
            String columnName = SqlBeanUtil.getTableFieldName(field, sqlTable);
            Alter alter = alterMap.get(columnName);
            if (alter != null && (alter.getType() == AlterType.ADD || alter.getType() == AlterType.DROP)) {
                continue;
            }
            //如果CHANGE说明是改字段名
            if (alter != null && alter.getType() == AlterType.CHANGE) {
                targetColumnName = alter.getOldColumnName();
            } else {
                targetColumnName = columnName;
            }
            //新建表的字段
            Column column = new Column();
            column.setTableAlias(table.getAlias());
            column.setName(columnName);
            column.setAlias(column.getName());
            columnList.add(column);
            //备份表的字段
            Column targetColumn = new Column();
            targetColumn.setTableAlias(table.getAlias());
            targetColumn.setName(targetColumnName);
            targetColumn.setAlias(column.getName());
            targetColumnList.add(targetColumn);
        }
        // 重建表时把备份旧表（oldTableName）的数据复制回新建表（原表名）：
        // Copy 语义为 FROM copy.getTable() → INSERT INTO targetTableName
        Copy copy = new Copy();
        copy.setSqlBeanMeta(sqlBeanMeta);
        copy.setBeanClass(beanClass);
        copy.setTable(oldTableName);
        copy.setTargetSchema(table.getSchema());
        copy.setColumns(columnList.toArray(new Column[]{}));
        copy.setTargetTableName(table.getName());
        copy.setTargetColumns(targetColumnList.toArray(new Column[]{}));
        sqlList.add(SqlHelper.buildCopy(copy));
        return sqlList;
    }

    @Override
    public void appendPageSuffix(StringBuilder sqlSb, Select select, String orderSql, Integer[] pageParam) {
        //SQLite count查询不进行分页处理
        if (select.isCount()) {
            return;
        }
        sqlSb.append(SqlConstant.LIMIT);
        sqlSb.append(pageParam[1]);
        sqlSb.append(SqlConstant.OFFSET);
        sqlSb.append(pageParam[0]);
    }

    @Override
    public void appendLockClause(StringBuilder sqlSb, Select select) {
        LockType lockType = select.getLockType();
        if (lockType == null || lockType == LockType.NONE) {
            return;
        }
        // SQLite 没有 SELECT ... FOR UPDATE / FOR SHARE 语法（其事务本身就是库级/表级锁），
        // 也没有表提示钩子可替代。这里显式告警而不是静默丢弃，
        // 否则用户调用 forUpdate()/forShare() 会误以为已加上悲观锁。
        logger.warning("SQLite 不支持行锁子句（FOR UPDATE / FOR SHARE），"
                + lockType.name() + " 已被忽略；SQLite 的并发控制请依赖事务（如 BEGIN IMMEDIATE）或应用层锁");
    }

    @Override
    public String addRemarks(boolean isTable, Alter item, String escape) {
        return null;
    }

    @Override
    public void appendUpsertSuffix(StringBuilder sqlSb, Upsert<?> upsert, List<String> fieldNames, List<String> valueRows) {
        String escape = SqlBeanUtil.getEscape(upsert);
        boolean toUpper = SqlBeanUtil.isToUpperCase(upsert);
        if (upsert.isDoNothing()) {
            sqlSb.append(SqlConstant.ON_CONFLICT);
            if (upsert.getConflictColumns() != null && !upsert.getConflictColumns().isEmpty()) {
                sqlSb.append(SqlConstant.BEGIN_BRACKET)
                        .append(String.join(SqlConstant.COMMA, escapeConflict(upsert, escape, toUpper)))
                        .append(SqlConstant.END_BRACKET);
            }
            sqlSb.append(SqlConstant.DO_NOTHING);
            return;
        }
        if (upsert.getConflictColumns() == null || upsert.getConflictColumns().isEmpty()) {
            logger.warning("SQLite 的 ON CONFLICT DO UPDATE 必须指定冲突列（onConflict），已忽略 UPSERT 后缀，降级为普通 INSERT");
            return;
        }
        List<String> assigns = SqlHelper.buildUpsertAssignments(upsert, fieldNames, "",
                col -> SqlConstant.EXCLUDED + SqlConstant.POINT + col);
        if (assigns.isEmpty()) {
            logger.warning("UPSERT 未指定任何更新项，SQLite 下已忽略 DO UPDATE，降级为普通 INSERT");
            return;
        }
        sqlSb.append(SqlConstant.ON_CONFLICT);
        sqlSb.append(SqlConstant.BEGIN_BRACKET)
                .append(String.join(SqlConstant.COMMA, escapeConflict(upsert, escape, toUpper)))
                .append(SqlConstant.END_BRACKET);
        sqlSb.append(SqlConstant.DO_UPDATE_SET);
        sqlSb.append(String.join(SqlConstant.COMMA, assigns));
    }

    private static List<String> escapeConflict(Upsert<?> upsert, String escape, boolean toUpper) {
        List<String> list = new ArrayList<>();
        for (Column c : upsert.getConflictColumns()) {
            list.add(escape + c.getName(toUpper) + escape);
        }
        return list;
    }

    @Override
    public String getSchemaSql(SqlBeanMeta sqlBeanMeta, String schemaName) {
        return null;
    }

    @Override
    public String getCreateSchemaSql(SqlBeanMeta sqlBeanMeta, String schemaName) {
        return null;
    }

    @Override
    public String getDropSchemaSql(SqlBeanMeta sqlBeanMeta, String schemaName) {
        return null;
    }

}
