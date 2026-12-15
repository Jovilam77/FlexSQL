package cn.vonce.sql.java.provider;

import cn.vonce.sql.bean.*;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.exception.SqlBeanException;
import cn.vonce.sql.helper.Wrapper;
import cn.vonce.sql.provider.SqlBeanProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 通用的数据库操作sql语句生成
 *
 * @author Jovi
 * @version 1.0
 * @email imjovi@qq.com
 * @date 2018年5月15日下午2:23:47
 */
public class MybatisSqlBeanProvider {

    /**
     * 根据id条件查询
     *
     * @param map
     * @return
     */
    public String selectById(Map<String, Object> map) {
        Class<?> returnType = null;
        if (map.containsKey("returnType")) {
            returnType = (Class<?>) map.get("returnType");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.selectByIdSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), returnType, map.get("id"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据id条件查询
     *
     * @param map
     * @return
     */
    public String selectByIds(Map<String, Object> map) {
        Class<?> returnType = null;
        if (map.containsKey("returnType")) {
            returnType = (Class<?>) map.get("returnType");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.selectByIdsSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), returnType, (Object[]) map.get("ids"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据条件查询
     *
     * @param map
     * @return
     */
    public String selectBy(Map<String, Object> map) {
        Paging paging = null;
        Class<?> returnType = null;
        if (map.containsKey("paging")) {
            paging = (Paging) map.get("paging");
        }
        if (map.containsKey("returnType")) {
            returnType = (Class<?>) map.get("returnType");
        }
        Object[] args = null;
        if (map.containsKey("args")) {
            args = (Object[]) map.get("args");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.selectBySql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), returnType, paging, (String) map.get("where"), args, bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据条件查询统计
     *
     * @param map
     * @return
     */
    public String countBy(Map<String, Object> map) {
        Object[] args = null;
        if (map.containsKey("args")) {
            args = (Object[]) map.get("args");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.countBySql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (String) map.get("where"), args, bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 查询全部
     *
     * @param map
     * @return
     */
    public String selectAll(Map<String, Object> map) {
        Paging paging = null;
        Class<?> returnType = null;
        if (map.containsKey("paging")) {
            paging = (Paging) map.get("paging");
        }
        if (map.containsKey("returnType")) {
            returnType = (Class<?>) map.get("returnType");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.selectAllSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), returnType, paging, bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据自定义条件查询（可自动分页）
     *
     * @param map
     * @return
     */
    public String select(Map<String, Object> map) {
        Class<?> returnType = null;
        if (map.containsKey("returnType")) {
            returnType = (Class<?>) map.get("returnType");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.selectSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), returnType, (Select) map.get("select"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据自定义条件统计
     *
     * @param map
     * @return
     */
    public String count(Map<String, Object> map) {
        Class<?> returnType = null;
        if (map.containsKey("returnType")) {
            returnType = (Class<?>) map.get("returnType");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.countSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), returnType, (Select) map.get("select"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据id条件删除
     *
     * @param map
     * @return
     */
    public String deleteById(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.deleteByIdSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), map.get("id"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据条件删除
     *
     * @param map
     * @return
     */
    public String deleteBy(Map<String, Object> map) {
        Object[] args = null;
        if (map.containsKey("args")) {
            args = (Object[]) map.get("args");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.deleteBySql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (String) map.get("where"), args, bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 删除
     *
     * @param map
     * @return
     */
    public String delete(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.deleteSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (Delete) map.get("delete"), (boolean) map.get("ignore"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 逻辑删除
     *
     * @param map
     * @return
     */
    public String logicallyDeleteById(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.logicallyDeleteByIdSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), map.get("id"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据条件逻辑删除
     *
     * @param map
     * @return
     */
    public String logicallyDeleteBy(Map<String, Object> map) {
        Object[] args = null;
        if (map.containsKey("args")) {
            args = (Object[]) map.get("args");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.logicallyDeleteBySql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (String) map.get("where"), args, bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据条件逻辑删除
     *
     * @param map
     * @return
     */
    public String logicallyDeleteByWrapper(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.logicallyDeleteBySql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (Wrapper) map.get("wrapper"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 更新
     *
     * @param map
     * @return
     */
    public String update(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.updateSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (Update) map.get("update"), (boolean) map.get("ignore"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据id条件更新
     *
     * @param map
     * @return
     */
    public String updateById(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.updateByIdSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), map.get("bean"), map.get("id"), (boolean) map.get("updateNotNull"), (boolean) map.get("optimisticLock"), (Column[]) map.get("filterColumns"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据实体类id条件更新
     *
     * @param map
     * @return
     */
    public String updateByBeanId(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.updateByBeanIdSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), map.get("bean"), (boolean) map.get("updateNotNull"), (boolean) map.get("optimisticLock"), (Column[]) map.get("filterColumns"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据条件更新
     *
     * @param map
     * @return
     */
    public String updateBy(Map<String, Object> map) {
        Object[] args = null;
        if (map.containsKey("args")) {
            args = (Object[]) map.get("args");
        }
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.updateBySql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), map.get("bean"), (boolean) map.get("updateNotNull"), (boolean) map.get("optimisticLock"), (Column[]) map.get("filterColumns"), (String) map.get("where"), args, bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 根据实体类字段条件更新
     *
     * @param map
     * @return
     */
    public String updateByBean(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.updateByBeanSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), map.get("bean"), (boolean) map.get("updateNotNull"), (boolean) map.get("optimisticLock"), (String) map.get("where"), (Column[]) map.get("filterColumns"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 插入数据
     *
     * @param map
     * @return
     */
    public String insertBean(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.insertBeanSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), map.get("beanList"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 插入数据
     *
     * @param map
     * @return
     */
    public String insert(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.insertSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (Insert) map.get("insert"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 删除表
     *
     * @param map
     * @return
     */
    public String drop(Map<String, Object> map) {
        return SqlBeanProvider.dropTableSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"));
    }

    /**
     * 创建表
     *
     * @param map
     * @return
     */
    public String create(Map<String, Object> map) {
        return SqlBeanProvider.createTableSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"));
    }

    /**
     * 获取表名列表
     *
     * @param map
     * @return
     */
    public String selectTableList(Map<String, Object> map) {
        return SqlBeanProvider.selectTableListSql((SqlBeanMeta) map.get("sqlBeanMeta"), (String) map.get("schema"), (String) map.get("name"));
    }

    /**
     * 获取列信息列表
     *
     * @param map
     * @return
     */
    public String selectColumnInfoList(Map<String, Object> map) {
        return SqlBeanProvider.selectColumnListSql((SqlBeanMeta) map.get("sqlBeanMeta"), (String) map.get("schema"), (String) map.get("name"));
    }

    /**
     * 备份表和数据
     *
     * @param map
     * @return
     */
    public String backup(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.backupSql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (Wrapper) map.get("wrapper"), (String) map.get("targetSchema"), (String) map.get("targetTableName"), (Column[]) map.get("columns"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 复制数据到指定表
     *
     * @param map
     * @return
     */
    public String copy(Map<String, Object> map) {
        List<Object> bindParams = new ArrayList<>();
        String sql = SqlBeanProvider.copySql((SqlBeanMeta) map.get("sqlBeanMeta"), (Class<?>) map.get("clazz"), (Wrapper) map.get("wrapper"), (String) map.get("targetSchema"), (String) map.get("targetTableName"), (Column[]) map.get("columns"), bindParams);
        return bindSql(map, sql, bindParams);
    }

    /**
     * 执行Sql
     *
     * @param sql
     * @return
     */
    public String executeSql(String sql) {
        return sql;
    }

    /**
     * 复制数据到指定表
     *
     * @param map
     * @return
     */
    public String databases(Map<String, Object> map) {
        return SqlBeanProvider.databaseSql((SqlBeanMeta) map.get("sqlBeanMeta"), (String) map.get("name"));
    }

    /**
     * 复制数据到指定表
     *
     * @param map
     * @return
     */
    public String createSchema(Map<String, Object> map) {
        return SqlBeanProvider.createSchemaSql((SqlBeanMeta) map.get("sqlBeanMeta"), (String) map.get("name"));
    }

    /**
     * 复制数据到指定表
     *
     * @param map
     * @return
     */
    public String dropSchema(Map<String, Object> map) {
        return SqlBeanProvider.dropSchemaSql((SqlBeanMeta) map.get("sqlBeanMeta"), (String) map.get("name"));
    }

    /**
     * 把 SQL 中的 {@code ?} 按顺序改写为 MyBatis 的 {@code #{_pN}} 占位符，并把绑定值写入参数 map（键 {@code _pN}）。
     * <p>
     * MyBatis 3.4 的 Provider 机制把本方法拿到的参数 map 原样作为 BoundSql 的 parameterObject，
     * 因此往 map 注入 {@code _pN} 后，{@code #{_pN}} 可解析出真实值交给 PreparedStatement 绑定，
     * 值不会拼进 SQL 文本。单引号 / 双引号字符串字面量内的 {@code ?} 不会被误改。
     * </p>
     *
     * @param map        参数 map（同时作为输出载体写入 _pN 键）
     * @param sql        SqlBeanProvider 生成的 SQL（绑定模式下值已为 ? 占位符）
     * @param bindParams 按 SQL 中出现顺序收集的绑定值
     * @return 改写后的 MyBatis SQL
     */
    private static String bindSql(Map<String, Object> map, String sql, List<Object> bindParams) {
        if (sql == null || bindParams == null || bindParams.isEmpty()) {
            return sql;
        }
        StringBuilder sb = new StringBuilder(sql.length() + bindParams.size() * 8);
        int paramIndex = 0;
        char quote = 0;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (quote != 0) {
                sb.append(c);
                if (c == quote) {
                    // SQL 中连续两个引号表示转义
                    if (i + 1 < sql.length() && sql.charAt(i + 1) == quote) {
                        sb.append(quote);
                        i++;
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
                sb.append(c);
                continue;
            }
            if (c == '?') {
                if (paramIndex >= bindParams.size()) {
                    throw new SqlBeanException("SQL 占位符数量多于绑定参数数量: sql=" + sql);
                }
                String key = "_p" + paramIndex;
                sb.append("#{").append(key).append('}');
                map.put(key, bindParams.get(paramIndex));
                paramIndex++;
                continue;
            }
            sb.append(c);
        }
        if (paramIndex != bindParams.size()) {
            throw new SqlBeanException("SQL 占位符数量(" + paramIndex + ")与绑定参数数量(" + bindParams.size() + ")不一致: sql=" + sql);
        }
        return sb.toString();
    }

}
