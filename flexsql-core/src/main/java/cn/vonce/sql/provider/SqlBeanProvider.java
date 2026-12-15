package cn.vonce.sql.provider;

import cn.vonce.sql.annotation.SqlColumn;
import cn.vonce.sql.annotation.SqlTable;
import cn.vonce.sql.bean.*;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.*;
import cn.vonce.sql.exception.SqlBeanException;
import cn.vonce.sql.helper.SqlHelper;
import cn.vonce.sql.helper.Wrapper;
import cn.vonce.sql.uitls.ReflectUtil;
import cn.vonce.sql.uitls.SqlBeanUtil;
import cn.vonce.sql.uitls.StringUtil;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * 通用的数据库操作sql语句生成
 *
 * @author Jovi
 * @version 1.0
 * @email imjovi@qq.com
 * @date 2018年5月15日下午2:23:47
 */
public class SqlBeanProvider {

    private static final Logger logger = Logger.getLogger(SqlBeanProvider.class.getName());

    /**
     * 根据id条件查询
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param returnType
     * @param id
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String selectByIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Object id) {
        return selectByIdSql(sqlBeanMeta, clazz, returnType, id, null);
    }

    /**
     * 根据id条件查询（绑定参数版）
     * <p>
     * 值渲染为 {@code ?}，绑定值按顺序追加到 {@code bindParams}（{@code bindParams} 为 null 时
     * 强制字面量渲染，等价于旧签名）。
     * </p>
     *
     * @param bindParams 绑定参数出参列表，可为 null
     * @return SQL
     */
    public static String selectByIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Object id, List<Object> bindParams) {
        return selectByIdsSql(sqlBeanMeta, clazz, returnType, new Object[]{id}, bindParams);
    }

    /**
     * 根据ids条件查询
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param returnType
     * @param ids
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String selectByIdsSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Object... ids) {
        return selectByIdsSql(sqlBeanMeta, clazz, returnType, ids, null);
    }

    /**
     * 根据ids条件查询（绑定参数版）
     *
     * @param ids        主键数组
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String selectByIdsSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Object[] ids, List<Object> bindParams) {
        //如果returnType类与clazz的SqlTable一致，说明这两个对象指向的都是同一张表，那么returnType则继承于clazz并包装了额外的属性
        if (returnType != null && SqlBeanUtil.sqlTableIsConsistent(clazz, returnType)) {
            clazz = returnType;
        }
        Select select;
        Field idField;
        try {
            select = newSelect(sqlBeanMeta, clazz, false);
            idField = SqlBeanUtil.getIdField(clazz);
        } catch (SqlBeanException e) {
            logger.warning("Failed to build select by ID SQL: " + e.getMessage());
            return null;
        }
        prepareBindMode(select, bindParams);
        Column column = SqlBeanUtil.getColumnByField(idField, clazz);
        if (ids.length > 1) {
            select.where().in(column, ids);
        } else {
            select.where().eq(column, ids[0]);
        }
        return finishBind(SqlHelper.buildSelectSql(select), select, bindParams);
    }

    /**
     * 根据条件查询
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param returnType
     * @param paging
     * @param where
     * @param args
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String selectBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Paging paging, String where, Object... args) {
        return selectBySql(sqlBeanMeta, clazz, returnType, paging, where, args, null);
    }

    /**
     * 根据条件查询（绑定参数版）
     *
     * @param args       where 中 {@code ?} 对应的参数
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String selectBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Paging paging, String where, Object[] args, List<Object> bindParams) {
        //如果returnType类与clazz的SqlTable一致，说明这两个对象指向的都是同一张表，那么returnType则继承于clazz并包装了额外的属性
        if (returnType != null && SqlBeanUtil.sqlTableIsConsistent(clazz, returnType)) {
            clazz = returnType;
        }
        Select select = newSelect(sqlBeanMeta, clazz, false);
        prepareBindMode(select, bindParams);
        select.where(where, args);
        setPaging(select, paging, clazz);
        return finishBind(SqlHelper.buildSelectSql(select), select, bindParams);
    }

    /**
     * 根据条件查询统计
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param where
     * @param args
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String countBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, String where, Object[] args) {
        return countBySql(sqlBeanMeta, clazz, where, args, null);
    }

    /**
     * 根据条件查询统计（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String countBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, String where, Object[] args, List<Object> bindParams) {
        Select select = newSelect(sqlBeanMeta, clazz, true);
        prepareBindMode(select, bindParams);
        select.where(where, args);
        return finishBind(SqlHelper.buildSelectSql(select), select, bindParams);
    }

    /**
     * 查询全部
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param returnType
     * @param paging
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String selectAllSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Paging paging) {
        return selectAllSql(sqlBeanMeta, clazz, returnType, paging, null);
    }

    /**
     * 查询全部（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String selectAllSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Paging paging, List<Object> bindParams) {
        //如果returnType类与clazz的SqlTable一致，说明这两个对象指向的都是同一张表，那么returnType则继承于clazz并包装了额外的属性
        if (returnType != null && SqlBeanUtil.sqlTableIsConsistent(clazz, returnType)) {
            clazz = returnType;
        }
        Select select = newSelect(sqlBeanMeta, clazz, false);
        prepareBindMode(select, bindParams);
        setPaging(select, paging, clazz);
        return finishBind(SqlHelper.buildSelectSql(select), select, bindParams);
    }

    /**
     * 根据自定义条件查询（可自动分页）
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param returnType
     * @param select
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String selectSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Select select) {
        return selectSql(sqlBeanMeta, clazz, returnType, select, null);
    }

    /**
     * 根据自定义条件查询（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String selectSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Select select, List<Object> bindParams) {
        //如果returnType类与clazz的SqlTable一致，说明这两个对象指向的都是同一张表，那么returnType则继承于clazz并包装了额外的属性
        if (returnType != null && SqlBeanUtil.sqlTableIsConsistent(clazz, returnType)) {
            clazz = returnType;
        }
        if (select.getSqlBeanMeta() == null) {
            select.setSqlBeanMeta(sqlBeanMeta);
        }
        Boolean prevBindMode = select.getBindMode();
        prepareBindMode(select, bindParams);
        try {
            try {
                SqlTable sqlTable = SqlBeanUtil.getSqlTable(clazz);
                select.setColumnList(SqlBeanUtil.getSelectColumns(clazz, select.getFilterColumns(), select.getColumnList()));
                if (select.getPage() != null && select.getSqlBeanMeta().getDbType() == DbType.SQLServer) {
                    select.getPage().setIdName(SqlBeanUtil.getTableFieldName(SqlBeanUtil.getIdField(clazz), sqlTable));
                }
            } catch (SqlBeanException e) {
                logger.warning("Failed to build select SQL: " + e.getMessage());
                return null;
            }
            return finishBind(setSelectAndBuild(clazz, select), select, bindParams);
        } finally {
            select.setBindMode(prevBindMode);
        }
    }

    /**
     * 根据自定义条件统计
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param returnType
     * @param select
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String countSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Select select) {
        return countSql(sqlBeanMeta, clazz, returnType, select, null);
    }

    /**
     * 根据自定义条件统计（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String countSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Class<?> returnType, Select select, List<Object> bindParams) {
        //如果returnType类与clazz的SqlTable一致，说明这两个对象指向的都是同一张表，那么returnType则继承于clazz并包装了额外的属性
        if (returnType != null && SqlBeanUtil.sqlTableIsConsistent(clazz, returnType)) {
            clazz = returnType;
        }
        if (select.getSqlBeanMeta() == null) {
            select.setSqlBeanMeta(sqlBeanMeta);
        }
        select.count(true);
        Boolean prevBindMode = select.getBindMode();
        prepareBindMode(select, bindParams);
        try {
            return finishBind(setSelectAndBuild(clazz, select), select, bindParams);
        } finally {
            select.setBindMode(prevBindMode);
        }
    }

    /**
     * 根据id条件删除
     *
     * @param clazz
     * @param id
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String deleteByIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object id) {
        return deleteByIdSql(sqlBeanMeta, clazz, id, null);
    }

    /**
     * 根据id条件删除（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String deleteByIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object id, List<Object> bindParams) {
        //如果是逻辑删除那么将Delete对象转为Update对象
        if (SqlBeanUtil.checkLogically(clazz)) {
            return logicallyDeleteByIdSql(sqlBeanMeta, clazz, id, bindParams);
        }
        if (StringUtil.isEmpty(id)) {
            try {
                throw new SqlBeanException("deleteByIdSql id不能为空");
            } catch (SqlBeanException e) {
                logger.warning("deleteByIdSql id is empty: " + e.getMessage());
                return null;
            }
        }
        Delete delete = new Delete();
        delete.setSqlBeanMeta(sqlBeanMeta);
        delete.setTable(clazz);
        delete.setBeanClass(clazz);
        setSchema(delete, clazz);
        Field idField;
        try {
            idField = SqlBeanUtil.getIdField(clazz);
        } catch (SqlBeanException e) {
            logger.warning("Failed to get ID field for delete: " + e.getMessage());
            return null;
        }
        SqlTable sqlTable = SqlBeanUtil.getSqlTable(clazz);
        prepareBindMode(delete, bindParams);
        delete.where().in(SqlBeanUtil.getTableFieldName(idField, sqlTable), id);
        return finishBind(SqlHelper.buildDeleteSql(delete), delete, bindParams);
    }

    /**
     * 根据条件删除
     *
     * @param clazz
     * @param where
     * @param args
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String deleteBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, String where, Object[] args) {
        return deleteBySql(sqlBeanMeta, clazz, where, args, null);
    }

    /**
     * 根据条件删除（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String deleteBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, String where, Object[] args, List<Object> bindParams) {
        //如果是逻辑删除那么将Delete对象转为Update对象
        if (SqlBeanUtil.checkLogically(clazz)) {
            return logicallyDeleteBySql(sqlBeanMeta, clazz, where, args, bindParams);
        }
        Delete delete = new Delete();
        delete.setSqlBeanMeta(sqlBeanMeta);
        delete.setTable(clazz);
        prepareBindMode(delete, bindParams);
        delete.where(where, args);
        setSchema(delete, clazz);
        return finishBind(SqlHelper.buildDeleteSql(delete), delete, bindParams);
    }

    /**
     * 删除
     *
     * @param clazz
     * @param delete
     * @param ignore
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String deleteSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Delete delete, boolean ignore) {
        return deleteSql(sqlBeanMeta, clazz, delete, ignore, null);
    }

    /**
     * 删除（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String deleteSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Delete delete, boolean ignore, List<Object> bindParams) {
        //如果是逻辑删除那么将Delete对象转为Update对象
        if (delete.isLogicallyDelete() && SqlBeanUtil.checkLogically(clazz)) {
            Update<Object> update = new Update();
            update.setSqlBeanMeta(sqlBeanMeta);
            update.setTable(clazz);
            update.bean(newLogicallyDeleteBean(clazz));
            update.where(delete.getWhereWrapper());
            update.where(delete.getWhere(), delete.getArgs());
            update.where().setDataList(delete.where().getDataList());
            SqlBeanUtil.inheritBindMode(delete, update);
            return updateSql(sqlBeanMeta, clazz, update, ignore, bindParams);
        }
        if (delete.getSqlBeanMeta() == null) {
            delete.setSqlBeanMeta(sqlBeanMeta);
        }
        if (delete.getTable().isNotSet()) {
            delete.setTable(clazz);
        }
        if (delete.getBeanClass() == null) {
            delete.setBeanClass(clazz);
        }
        setSchema(delete, clazz);
        Boolean prevBindMode = delete.getBindMode();
        prepareBindMode(delete, bindParams);
        try {
            if (ignore || (!delete.where().getDataList().isEmpty() || StringUtil.isNotEmpty(delete.getWhere()) || !delete.getWhereWrapper().getDataList().isEmpty())) {
                return finishBind(SqlHelper.buildDeleteSql(delete), delete, bindParams);
            } else {
                try {
                    throw new SqlBeanException("该delete sql未设置where条件，如果确实不需要where条件，请使用delete(Select select, boolean ignore)");
                } catch (SqlBeanException e) {
                    logger.warning("Delete SQL has no WHERE condition: " + e.getMessage());
                    return null;
                }
            }
        } finally {
            delete.setBindMode(prevBindMode);
        }
    }

    /**
     * 逻辑删除
     *
     * @param clazz
     * @param id
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String logicallyDeleteByIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object id) {
        return logicallyDeleteByIdSql(sqlBeanMeta, clazz, id, null);
    }

    /**
     * 逻辑删除（按 id，绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String logicallyDeleteByIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object id, List<Object> bindParams) {
        Update update = new Update();
        try {
            update.setSqlBeanMeta(sqlBeanMeta);
            update.setTable(clazz);
            update.bean(newLogicallyDeleteBean(clazz));
            Field idField = SqlBeanUtil.getIdField(clazz);
            SqlTable sqlTable = SqlBeanUtil.getSqlTable(clazz);
            prepareBindMode(update, bindParams);
            update.where().in(SqlBeanUtil.getTableFieldName(idField, sqlTable), id);
            setSchema(update, clazz);
        } catch (SqlBeanException e) {
            logger.warning("Failed to build logically delete by ID SQL: " + e.getMessage());
            return null;
        }
        return finishBind(SqlHelper.buildUpdateSql(update), update, bindParams);
    }

    /**
     * 逻辑删除
     *
     * @param clazz
     * @param where
     * @param args
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String logicallyDeleteBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, String where, Object[] args) {
        return logicallyDeleteBySql(sqlBeanMeta, clazz, where, args, null);
    }

    /**
     * 逻辑删除（按条件，绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String logicallyDeleteBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, String where, Object[] args, List<Object> bindParams) {
        Update update = new Update();
        try {
            update.setSqlBeanMeta(sqlBeanMeta);
            update.setTable(clazz);
            update.bean(newLogicallyDeleteBean(clazz));
            prepareBindMode(update, bindParams);
            update.where(where, args);
            setSchema(update, clazz);
        } catch (SqlBeanException e) {
            logger.warning("Failed to build logically delete by SQL (where/args): " + e.getMessage());
            return null;
        }
        return finishBind(SqlHelper.buildUpdateSql(update), update, bindParams);
    }

    /**
     * 逻辑删除
     *
     * @param clazz
     * @param wrapper
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String logicallyDeleteBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Wrapper wrapper) {
        return logicallyDeleteBySql(sqlBeanMeta, clazz, wrapper, null);
    }

    /**
     * 逻辑删除（按条件包装器，绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String logicallyDeleteBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Wrapper wrapper, List<Object> bindParams) {
        Update update = new Update();
        try {
            update.setSqlBeanMeta(sqlBeanMeta);
            update.setTable(clazz);
            update.bean(newLogicallyDeleteBean(clazz));
            prepareBindMode(update, bindParams);
            update.where(wrapper);
            setSchema(update, clazz);
        } catch (SqlBeanException e) {
            logger.warning("Failed to build logically delete by wrapper: " + e.getMessage());
            return null;
        }
        return finishBind(SqlHelper.buildUpdateSql(update), update, bindParams);
    }

    /**
     * 更新
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param update
     * @param ignore
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String updateSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Update update, boolean ignore) {
        return updateSql(sqlBeanMeta, clazz, update, ignore, null);
    }

    /**
     * 更新（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String updateSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Update update, boolean ignore, List<Object> bindParams) {
        if (update.getSqlBeanMeta() == null) {
            update.setSqlBeanMeta(sqlBeanMeta);
        }
        if (update.getTable().isNotSet()) {
            update.setTable(clazz);
        }
        if (update.getBeanClass() == null) {
            update.setBeanClass(clazz);
        }
        setSchema(update, clazz);
        Boolean prevBindMode = update.getBindMode();
        prepareBindMode(update, bindParams);
        try {
            if (ignore || (!update.where().getDataList().isEmpty() || StringUtil.isNotEmpty(update.getWhere()) || !update.getWhereWrapper().getDataList().isEmpty())) {
                return finishBind(SqlHelper.buildUpdateSql(update), update, bindParams);
            } else {
                try {
                    throw new SqlBeanException("该update sql未设置where条件，如果确实不需要where条件，请使用update(Select select, boolean ignore)");
                } catch (SqlBeanException e) {
                    logger.warning("Update SQL has no WHERE condition: " + e.getMessage());
                }
                return null;
            }
        } finally {
            update.setBindMode(prevBindMode);
        }
    }

    /**
     * 根据实体类id条件更新
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param bean
     * @param updateNotNull
     * @param optimisticLock
     * @param filterColumns
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String updateByIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, Object id, boolean updateNotNull, boolean optimisticLock, Column[] filterColumns) {
        return updateByIdSql(sqlBeanMeta, clazz, bean, id, updateNotNull, optimisticLock, filterColumns, null);
    }

    /**
     * 根据实体类id条件更新（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String updateByIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, Object id, boolean updateNotNull, boolean optimisticLock, Column[] filterColumns, List<Object> bindParams) {
        if (StringUtil.isEmpty(id)) {
            try {
                throw new SqlBeanException("updateByIdSql id不能为空");
            } catch (SqlBeanException e) {
                logger.warning("updateByIdSql id is empty: " + e.getMessage());
                return null;
            }
        }
        Update update = newUpdate(sqlBeanMeta, clazz, bean, updateNotNull, optimisticLock);
        update.filterFields(filterColumns);
        prepareBindMode(update, bindParams);
        Field idField;
        try {
            idField = SqlBeanUtil.getIdField(bean.getClass());
        } catch (SqlBeanException e) {
            logger.warning("Failed to get ID field for updateById: " + e.getMessage());
            return null;
        }
        SqlTable sqlTable = SqlBeanUtil.getSqlTable(clazz);
        update.where().eq(SqlBeanUtil.getTableFieldName(idField, sqlTable), id);
        return finishBind(SqlHelper.buildUpdateSql(update), update, bindParams);
    }

    /**
     * 根据实体类id条件更新
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param bean
     * @param updateNotNull
     * @param optimisticLock
     * @param filterColumns
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String updateByBeanIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, boolean updateNotNull, boolean optimisticLock, Column[] filterColumns) {
        return updateByBeanIdSql(sqlBeanMeta, clazz, bean, updateNotNull, optimisticLock, filterColumns, null);
    }

    /**
     * 根据实体类id条件更新（主键取自 bean，绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String updateByBeanIdSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, boolean updateNotNull, boolean optimisticLock, Column[] filterColumns, List<Object> bindParams) {
        Update update = newUpdate(sqlBeanMeta, clazz, bean, updateNotNull, optimisticLock);
        update.filterFields(filterColumns);
        prepareBindMode(update, bindParams);
        Field idField;
        try {
            idField = SqlBeanUtil.getIdField(bean.getClass());
            Object id = ReflectUtil.instance().get(bean.getClass(), bean, idField.getName());
            if (StringUtil.isEmpty(id)) {
                try {
                    throw new SqlBeanException("updateByBeanIdSql id不能为空");
                } catch (SqlBeanException e) {
                    logger.warning("updateByBeanIdSql id is empty: " + e.getMessage());
                    return null;
                }
            }
            SqlTable sqlTable = SqlBeanUtil.getSqlTable(clazz);
            update.where().eq(SqlBeanUtil.getTableFieldName(idField, sqlTable), id);
        } catch (SqlBeanException e) {
            logger.warning("Failed to process updateByBeanId: " + e.getMessage());
            return null;
        }
        return finishBind(SqlHelper.buildUpdateSql(update), update, bindParams);
    }

    /**
     * 根据条件更新
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param bean
     * @param updateNotNull
     * @param optimisticLock
     * @param filterColumns
     * @param where
     * @param args
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String updateBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, boolean updateNotNull, boolean optimisticLock, Column[] filterColumns, String where, Object[] args) {
        return updateBySql(sqlBeanMeta, clazz, bean, updateNotNull, optimisticLock, filterColumns, where, args, null);
    }

    /**
     * 根据条件更新（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String updateBySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, boolean updateNotNull, boolean optimisticLock, Column[] filterColumns, String where, Object[] args, List<Object> bindParams) {
        Update update = newUpdate(sqlBeanMeta, clazz, bean, updateNotNull, optimisticLock);
        update.filterFields(filterColumns);
        prepareBindMode(update, bindParams);
        update.where(where, args);
        return finishBind(SqlHelper.buildUpdateSql(update), update, bindParams);
    }

    /**
     * 根据实体类字段条件更新
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param bean
     * @param updateNotNull
     * @param optimisticLock
     * @param where
     * @param filterColumns
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String updateByBeanSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, boolean updateNotNull, boolean optimisticLock, String where, Column[] filterColumns) {
        return updateByBeanSql(sqlBeanMeta, clazz, bean, updateNotNull, optimisticLock, where, filterColumns, null);
    }

    /**
     * 根据实体类字段条件更新（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String updateByBeanSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, boolean updateNotNull, boolean optimisticLock, String where, Column[] filterColumns, List<Object> bindParams) {
        Update update = newUpdate(sqlBeanMeta, clazz, bean, updateNotNull, optimisticLock);
        update.filterFields(filterColumns);
        prepareBindMode(update, bindParams);
        update.where(where);
        return finishBind(SqlHelper.buildUpdateSql(update), update, bindParams);
    }

    /**
     * 插入数据
     *
     * @param bean
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String insertBeanSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean) {
        return insertBeanSql(sqlBeanMeta, clazz, bean, null);
    }

    /**
     * 插入数据（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String insertBeanSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, List<Object> bindParams) {
        Insert insert = new Insert();
        insert.setSqlBeanMeta(sqlBeanMeta);
        insert.setTable(clazz);
        insert.setBeanClass(clazz);
        insert.setBean(SqlBeanUtil.getObjectArray(bean));
        prepareBindMode(insert, bindParams);
        setSchema(insert, clazz);
        return finishBind(SqlHelper.buildInsertSql(insert), insert, bindParams);
    }

    /**
     * 插入数据
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param insert
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String insertSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Insert insert) {
        return insertSql(sqlBeanMeta, clazz, insert, null);
    }

    /**
     * 插入数据（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String insertSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Insert insert, List<Object> bindParams) {
        if (insert.getSqlBeanMeta() == null) {
            insert.setSqlBeanMeta(sqlBeanMeta);
        }
        if (insert.getTable().isNotSet()) {
            insert.setTable(clazz);
        }
        if (insert.getBeanClass() == null) {
            insert.setBeanClass(clazz);
        }
        setSchema(insert, clazz);
        Boolean prevBindMode = insert.getBindMode();
        prepareBindMode(insert, bindParams);
        try {
            return finishBind(SqlHelper.buildInsertSql(insert), insert, bindParams);
        } finally {
            insert.setBindMode(prevBindMode);
        }
    }

    /**
     * 删除表
     *
     * @param sqlBeanMeta
     * @param clazz
     * @return
     */
    public static String dropTableSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz) {
        Drop drop = new Drop();
        drop.setSqlBeanMeta(sqlBeanMeta);
        drop.setTable(clazz);
        setSchema(drop, clazz);
        return SqlHelper.buildDrop(drop);
    }

    /**
     * 创建表
     *
     * @param sqlBeanMeta
     * @param clazz
     * @return
     */
    public static String createTableSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz) {
        Create create = new Create();
        create.setSqlBeanMeta(sqlBeanMeta);
        create.setTable(clazz);
        create.setBeanClass(clazz);
        setSchema(create, clazz);
        return SqlHelper.buildCreateSql(create);
    }

    /**
     * 获取表名列表
     *
     * @param sqlBeanMeta
     * @param schema
     * @param name
     * @return
     */
    public static String selectTableListSql(SqlBeanMeta sqlBeanMeta, String schema, String name) {
        if (sqlBeanMeta.getSqlBeanConfig().getToUpperCase() != null && sqlBeanMeta.getSqlBeanConfig().getToUpperCase() && StringUtil.isNotEmpty(name)) {
            name = name.toUpperCase();
        }
        return sqlBeanMeta.getDbType().getSqlDialect().getTableListSql(sqlBeanMeta, schema, name);
    }

    /**
     * 获取列信息列表
     *
     * @param sqlBeanMeta
     * @param schema
     * @param name
     * @return
     */
    public static String selectColumnListSql(SqlBeanMeta sqlBeanMeta, String schema, String name) {
        if (sqlBeanMeta.getSqlBeanConfig().getToUpperCase() != null && sqlBeanMeta.getSqlBeanConfig().getToUpperCase() && StringUtil.isNotEmpty(name)) {
            name = name.toUpperCase();
        }
        return sqlBeanMeta.getDbType().getSqlDialect().getColumnListSql(sqlBeanMeta, schema, name);
    }

    /**
     * 备份表和数据
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param wrapper
     * @param targetTableName
     * @param columns
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String backupSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Wrapper wrapper, String targetSchema, String targetTableName, Column[] columns) {
        return backupSql(sqlBeanMeta, clazz, wrapper, targetSchema, targetTableName, columns, null);
    }

    /**
     * 备份表和数据（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String backupSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Wrapper wrapper, String targetSchema, String targetTableName, Column[] columns, List<Object> bindParams) {
        Backup backup = new Backup();
        backup.setSqlBeanMeta(sqlBeanMeta);
        backup.setTable(clazz);
        backup.setColumns(columns);
        backup.setTargetSchema(targetSchema);
        backup.setTargetTableName(targetTableName);
        prepareBindMode(backup, bindParams);
        backup.where(wrapper);
        setSchema(backup, clazz);
        return finishBind(SqlHelper.buildBackup(backup), backup, bindParams);
    }

    /**
     * 复制数据到指定表
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param wrapper
     * @param targetTableName
     * @param columns
     * @return
     */
    @Deprecated // 无绑定参数出参，强制字面量渲染；请改用带 List<Object> bindParams 参数的重载
    public static String copySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Wrapper wrapper, String targetSchema, String targetTableName, Column[] columns) {
        return copySql(sqlBeanMeta, clazz, wrapper, targetSchema, targetTableName, columns, null);
    }

    /**
     * 复制数据到指定表（绑定参数版）
     *
     * @param bindParams 绑定参数出参列表，可为 null（null 时强制字面量渲染）
     * @return SQL
     */
    public static String copySql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Wrapper wrapper, String targetSchema, String targetTableName, Column[] columns, List<Object> bindParams) {
        Copy copy = new Copy();
        copy.setSqlBeanMeta(sqlBeanMeta);
        copy.setTable(clazz);
        copy.setColumns(columns);
        copy.setTargetSchema(targetSchema);
        copy.setTargetTableName(targetTableName);
        prepareBindMode(copy, bindParams);
        copy.where(wrapper);
        return finishBind(SqlHelper.buildCopy(copy), copy, bindParams);
    }

    /**
     * 构建更改表结构sql
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param columnInfoList
     * @return
     */
    public static List<String> buildAlterSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, List<ColumnInfo> columnInfoList) {
        SqlTable sqlTable = clazz.getAnnotation(SqlTable.class);
        List<Field> fieldList = SqlBeanUtil.getBeanAllField(clazz);
        fieldList = fieldList.stream().filter(item -> !SqlBeanUtil.isIgnore(item)).collect(Collectors.toList());
        List<Alter> alterList = new ArrayList<>();
        Class constantClass = SqlBeanUtil.getConstantClass(clazz);
        for (int i = 0; i < fieldList.size(); i++) {
            Field field = fieldList.get(i);
            if (SqlBeanUtil.isIgnore(field)) {
                continue;
            }
            //如果该字段不设置自动同步表结构，则不会处理
            SqlColumn sqlColumn = field.getAnnotation(SqlColumn.class);
            Alter alter = new Alter();
            alter.setSqlBeanMeta(sqlBeanMeta);
            alter.setTable(clazz);
            String oldName = sqlColumn == null ? "" : (sqlBeanMeta.getSqlBeanConfig().getToUpperCase() != null && sqlBeanMeta.getSqlBeanConfig().getToUpperCase()) ? sqlColumn.oldName().toUpperCase() : sqlColumn.oldName();
            ColumnInfo columnInfo = SqlBeanUtil.buildColumnInfo(alter.getSqlBeanMeta(), field, sqlTable, sqlColumn, constantClass);
            boolean exist = false;

            //优先比较字段改名的
            for (int j = 0; j < columnInfoList.size(); j++) {
                if (sqlColumn != null && oldName.equalsIgnoreCase(columnInfoList.get(j).getName())) {
                    //存在此字段
                    exist = true;
                    //使用实体类中的字段信息与数据库中的字段信息做比较
                    List<AlterDifference> alterDifferenceList = SqlBeanUtil.columnInfoCompare(sqlBeanMeta, columnInfo, columnInfoList.get(j));
                    if (alterDifferenceList.size() > 0) {
                        alter.setType(AlterType.CHANGE);
                        alter.setColumnInfo(columnInfo);
                        alter.setOldColumnName(oldName);
                        alter.setDifferences(alterDifferenceList);
                        //只有MySQL、MariaDB需要处理
                        if (sqlBeanMeta.getDbType() == DbType.MySQL || sqlBeanMeta.getDbType() == DbType.MariaDB) {
                            if (j > 0) {
                                alter.setAfterColumnName(SqlBeanUtil.getTableFieldName(fieldList.get(i - 1), sqlTable));
                            }
                        }
                        alterList.add(alter);
                    }
                    break;
                }
            }
            //如果改名的字段已存在则跳过外层循环
            if (alter.getDifferences() != null) {
                continue;
            }
            //其次比较变更内容
            for (int j = 0; j < columnInfoList.size(); j++) {
                if (columnInfo.getName().equalsIgnoreCase(columnInfoList.get(j).getName())) {
                    //存在此字段
                    exist = true;
                    //使用实体类中的字段信息与数据库中的字段信息做比较
                    List<AlterDifference> alterDifferenceList = SqlBeanUtil.columnInfoCompare(sqlBeanMeta, columnInfo, columnInfoList.get(j));
                    if (alterDifferenceList.size() > 0) {
                        alter.setType(AlterType.MODIFY);
                        alter.setColumnInfo(columnInfo);
                        alter.setDifferences(alterDifferenceList);
                        //只有MySQL、MariaDB需要处理
                        if ((sqlBeanMeta.getDbType() == DbType.MySQL || sqlBeanMeta.getDbType() == DbType.MariaDB) && i > 0) {
                            alter.setAfterColumnName(SqlBeanUtil.getTableFieldName(fieldList.get(i - 1), sqlTable));
                        }
                        alterList.add(alter);
                    }
                    break;
                }
            }
            if (alter.getDifferences() != null) {
                continue;
            }
            //如果比较之后数据库中的表字段仍不存在实体类中的字段时，说明是新增
            if (!exist) {
                alter.setType(AlterType.ADD);
                alter.setColumnInfo(columnInfo);
                if ((sqlBeanMeta.getDbType() == DbType.MySQL || sqlBeanMeta.getDbType() == DbType.MariaDB) && i > 0) {
                    alter.setAfterColumnName(SqlBeanUtil.getTableFieldName(fieldList.get(i - 1), sqlTable));
                }
                alterList.add(alter);
            }
        }
        if (alterList.size() > 0) {
            return alterSql(sqlBeanMeta.getDbType(), alterList);
        }
        return null;
    }

    /**
     * 更改表结构sql
     *
     * @param dbType
     * @param alterList
     * @return
     */
    public static List<String> alterSql(DbType dbType, List<Alter> alterList) {
        return dbType.getSqlDialect().alterTable(alterList);
    }

    /**
     * 更改表备注sql
     *
     * @param sqlBeanMeta
     * @param clazz
     * @param remarks
     * @return
     */
    public static String alterRemarksSql(SqlBeanMeta sqlBeanMeta, Class<?> clazz, String remarks) {
        Alter alter = new Alter();
        alter.setSqlBeanMeta(sqlBeanMeta);
        alter.setTable(clazz);
        ColumnInfo columnInfo = new ColumnInfo();
        columnInfo.setRemarks(remarks);
        alter.setColumnInfo(columnInfo);
        String escape = SqlBeanUtil.getEscape(alter);
        return sqlBeanMeta.getDbType().getSqlDialect().addRemarks(true, alter, escape);
    }

    /**
     * 获取模式列表sql
     *
     * @param sqlBeanMeta
     * @param schemaName
     * @return
     */
    public static String databaseSql(SqlBeanMeta sqlBeanMeta, String schemaName) {
        return sqlBeanMeta.getDbType().getSqlDialect().getSchemaSql(sqlBeanMeta, schemaName);
    }

    /**
     * 创建模式sql
     *
     * @param sqlBeanMeta
     * @param schemaName
     * @return
     */
    public static String createSchemaSql(SqlBeanMeta sqlBeanMeta, String schemaName) {
        return sqlBeanMeta.getDbType().getSqlDialect().getCreateSchemaSql(sqlBeanMeta, schemaName);
    }

    /**
     * 删除模式sql
     *
     * @param sqlBeanMeta
     * @param schemaName
     * @return
     */
    public static String dropSchemaSql(SqlBeanMeta sqlBeanMeta, String schemaName) {
        return sqlBeanMeta.getDbType().getSqlDialect().getDropSchemaSql(sqlBeanMeta, schemaName);
    }

    /**
     * 绑定参数模式的准备：旧签名（bindParams 为 null，无参数出参可用）强制退回字面量渲染，
     * 新签名（bindParams 非 null）按配置（默认绑定参数）构建。
     *
     * @param common     本次构建的上下文对象
     * @param bindParams 绑定参数出参列表；null 表示旧签名
     */
    private static void prepareBindMode(Common common, List<Object> bindParams) {
        if (bindParams == null) {
            common.setBindMode(Boolean.FALSE);
        }
    }

    /**
     * 收尾：SQL 构建完成后把上下文收集到的绑定参数追加到出参列表
     *
     * @param sql        构建出的 SQL
     * @param common     本次构建的上下文对象（参数在其 bindParams 中）
     * @param bindParams 绑定参数出参列表；可为 null
     * @return sql 原样返回
     */
    private static String finishBind(String sql, Common common, List<Object> bindParams) {
        if (sql != null && bindParams != null) {
            bindParams.addAll(common.getBindParams());
        }
        return sql;
    }

    /**
     * 实例化Select
     *
     * @param clazz
     * @param isCount
     * @return
     * @throws SqlBeanException
     */
    private static Select newSelect(SqlBeanMeta sqlBeanMeta, Class<?> clazz, boolean isCount) {
        Select select = new Select();
        select.setSqlBeanMeta(sqlBeanMeta);
        select.setTable(clazz);
        select.setBeanClass(clazz);
        select.count(isCount);
        try {
            if (!isCount) {
                select.setColumnList(SqlBeanUtil.getSelectColumns(clazz, select.getFilterColumns(), null));
            }
            SqlBeanUtil.setJoin(select, clazz);
            setSchema(select, clazz);
        } catch (SqlBeanException | InstantiationException | IllegalAccessException e) {
            logger.warning("Failed to initialize select: " + e.getMessage());
            return null;
        } catch (InvocationTargetException e) {
            logger.warning("Failed to invoke method during select init: " + e.getMessage());
        } catch (NoSuchMethodException e) {
            logger.warning("Method not found during select init: " + e.getMessage());
        }
        return select;
    }

    /**
     * 设置SqlBean中的Select 并生成select sql
     *
     * @param clazz
     * @param select
     * @return
     * @throws SqlBeanException
     */
    private static String setSelectAndBuild(Class<?> clazz, Select select) {
        if (StringUtil.isEmpty(select.getTable().getName())) {
            Table table = SqlBeanUtil.getTable(clazz);
            select.getTable().setName(table.getName());
            if (StringUtil.isEmpty(select.getTable().getAlias())) {
                select.getTable().setAlias(table.getAlias());
            }
        }
        if (select.getBeanClass() == null) {
            select.setBeanClass(clazz);
        }
        setSchema(select, clazz);
        try {
            SqlBeanUtil.setJoin(select, clazz);
        } catch (SqlBeanException | InstantiationException | IllegalAccessException | NoSuchMethodException | InvocationTargetException e) {
            logger.warning("Failed to build select SQL: " + e.getMessage());
            return null;
        }
        return SqlHelper.buildSelectSql(select);
    }

    /**
     * 逻辑删除需要的对象
     *
     * @param clazz
     * @return
     * @throws IllegalAccessException
     */
    private static Object newLogicallyDeleteBean(Class<?> clazz) throws SqlBeanException {
        Object bean = null;
        try {
            bean = clazz.newInstance();
        } catch (IllegalAccessException e) {
            logger.warning("Failed to access instance for logical delete bean: " + e.getMessage());
        } catch (InstantiationException e) {
            logger.warning("Failed to instantiate logical delete bean: " + e.getMessage());
        }
        Field field = SqlBeanUtil.getLogicallyField(clazz);
        ReflectUtil.instance().set(bean.getClass(), bean, field.getName(), field.getType() == Boolean.class || field.getType() == boolean.class ? true : 1);
        return bean;
    }

    /**
     * 实例化Update
     *
     * @param bean
     * @param clazz
     * @param updateNotNull
     * @param optimisticLock
     * @return
     * @throws SqlBeanException
     */
    private static Update newUpdate(SqlBeanMeta sqlBeanMeta, Class<?> clazz, Object bean, boolean updateNotNull, boolean optimisticLock) {
        Update update = new Update();
        update.setSqlBeanMeta(sqlBeanMeta);
        update.setTable(clazz);
        update.setBeanClass(clazz);
        update.bean(bean).notNull(updateNotNull).optimisticLock(optimisticLock);
        setSchema(update, clazz);
        return update;
    }

    /**
     * 设置分页参数
     *
     * @param select
     * @param paging
     * @param clazz
     */
    private static void setPaging(Select select, Paging paging, Class<?> clazz) {
        if (paging != null) {
            if (select.getSqlBeanMeta().getDbType() == DbType.SQLServer) {
                try {
                    SqlTable sqlTable = SqlBeanUtil.getSqlTable(clazz);
                    select.page(SqlBeanUtil.getTableFieldName(SqlBeanUtil.getIdField(clazz), sqlTable), paging.getPagenum(), paging.getPagesize(), paging.getStartByZero());
                } catch (SqlBeanException e) {
                    logger.warning("Failed to set paging for SQLServer: " + e.getMessage());
                }
            } else {
                select.page(null, paging.getPagenum(), paging.getPagesize(), paging.getStartByZero());
            }
            select.orderBy(paging.getOrders());
        }
    }

    /**
     * 统一设置Schema
     *
     * 优先级：动态Schema（多租户上下文）> 程序显式设置 > 实体静态 @Table(schema)
     * 原实现仅在 common 的 schema 为空时才应用动态 schema，而实体在构建 common 时已注入静态
     * @Table(schema)，导致带静态 schema 的实体无法被动态 schema 覆盖（多租户失效）。
     * 现改为：动态上下文存在时优先采用，确保租户隔离；程序显式设置的 schema（与静态注解不同）予以保留。
     *
     * @param common
     * @param clazz
     */
    private static void setSchema(Common common, Class<?> clazz) {
        // 1. 动态Schema（多租户）优先级最高，确保租户隔离
        String dynSchema = DynSchemaContextHolder.getSchema();
        if (!StringUtil.isEmpty(dynSchema)) {
            // 动态 schema 直接拼入 SQL，需校验为合法标识符以防 SQL 注入（来源可能是外部租户标识）
            if (!SqlBeanUtil.isValidSqlIdentifier(dynSchema)) {
                throw new SqlBeanException("非法的动态Schema名称（可能存在SQL注入风险）：" + dynSchema);
            }
            common.getTable().setSchema(dynSchema);
            return;
        }
        // 2. 未设置动态Schema时，区分「程序显式设置」与「实体静态注解默认值」
        String current = common.getTable().getSchema();
        String staticSchema = SqlBeanUtil.getTable(clazz).getSchema();
        // 当前 schema 为空，或与静态注解一致（即未程序显式指定）时，回落到静态注解 schema
        if (StringUtil.isEmpty(current) || (staticSchema != null && staticSchema.equals(current))) {
            if (!StringUtil.isEmpty(staticSchema)) {
                common.getTable().setSchema(staticSchema);
            }
        }
        // 否则保留程序显式设置的 schema
    }

}
