package cn.vonce.sql.uitls;

import cn.vonce.sql.annotation.*;
import cn.vonce.sql.bean.*;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.constant.SqlConstant;
import cn.vonce.sql.define.*;
import cn.vonce.sql.enumerate.*;
import cn.vonce.sql.exception.SqlBeanException;
import cn.vonce.sql.helper.Cond;
import cn.vonce.sql.helper.Wrapper;
import cn.vonce.sql.json.JSONConvertImpl;
import cn.vonce.sql.json.JSONConvert;

import java.beans.Introspector;
import java.io.*;
import java.lang.invoke.SerializedLambda;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * SqlBean 工具类 Created by Jovi on 2018/6/17.
 */
public class SqlBeanUtil {

    private static final Logger logger = Logger.getLogger(SqlBeanUtil.class.getName());
    // 字段列表缓存
    private static final Map<Class<?>, List<Field>> beanAllFieldCache = new ConcurrentHashMap<>();
    // 是否是Android环境
    private static boolean isAndroidEnv;

    static {
        try {
            Class.forName("dalvik.system.BaseDexClassLoader");
            isAndroidEnv = true;
        } catch (Exception e) {
            isAndroidEnv = false;
        }
    }

    public static boolean isAndroidEnv() {
        return isAndroidEnv;
    }

    /**
     * 当前操作人解析器（可插拔）：用于 @SqlDefaultValue(user = true) 自动注入 createBy / updateBy 等。
     * 由业务层在应用启动时注册一次，例如从登录上下文 / ThreadLocal 取当前 userId。
     */
    private static Function<Class<?>, Object> currentUserSupplier;

    /**
     * 注册当前操作人解析器
     *
     * @param supplier 入参为字段类型，返回当前操作人（如 userId / userName）；返回 null 表示该字段本次不填充
     */
    public static void setCurrentUserSupplier(Function<Class<?>, Object> supplier) {
        currentUserSupplier = supplier;
    }

    /**
     * 获取当前操作人（供 @SqlDefaultValue(user = true) 调用）
     *
     * @param fieldType 字段类型
     * @return 操作人值；未注册解析器时返回 null
     */
    public static Object getCurrentUser(Class<?> fieldType) {
        if (currentUserSupplier == null) {
            logger.warning("未注册当前操作人解析器（SqlBeanUtil.setCurrentUserSupplier），@SqlDefaultValue(user=true) 将不会填充");
            return null;
        }
        try {
            return currentUserSupplier.apply(fieldType);
        } catch (Exception e) {
            logger.warning("获取当前操作人失败：" + e.getMessage());
            return null;
        }
    }

    /**
     * 安全 SQL 标识符正则：字母（含中文等 Unicode 字母）、数字、下划线、$ 和 #，且以非数字开头。
     */
    private static final Pattern SQL_IDENTIFIER = Pattern.compile("[\\p{L}_$#][\\p{L}\\p{N}_$#]*");

    /**
     * 安全列引用正则：标识符，或 {@code 表别名.标识符}（如 {@code u.user_name}）。
     * 绑定参数只能保护「值位置」，ORDER BY / GROUP BY / 条件字段名等标识符位置必须靠白名单式校验。
     */
    private static final Pattern SQL_COLUMN_REFERENCE = Pattern.compile("[\\p{L}_$#][\\p{L}\\p{N}_$#]*(\\.[\\p{L}_$#][\\p{L}\\p{N}_$#]*)?");

    /**
     * 校验是否为安全的 SQL 标识符（表名 / schema 名），防止 SQL 注入。
     *
     * @param name 待校验名称
     * @return 合法返回 true
     */
    public static boolean isValidSqlIdentifier(String name) {
        return name != null && SQL_IDENTIFIER.matcher(name).matches();
    }

    /**
     * 校验是否为安全的列引用（列名或 别名.列名），用于 ORDER BY / GROUP BY / 条件字段等标识符位置。
     *
     * @param name 待校验的列引用
     * @return 合法返回 true
     */
    public static boolean isValidSqlColumnReference(String name) {
        return name != null && SQL_COLUMN_REFERENCE.matcher(name).matches();
    }

    /**
     * 校验 SQL 标识符（表名 / 列名 / schema / 别名），不合法直接抛出异常。
     * 绑定参数无法覆盖标识符位置，动态来源（尤其是外部传入的排序字段、表名）必须先过此校验。
     *
     * @param name     待校验名称
     * @param position 位置说明（用于异常信息，如 "表名"、"ORDER BY 列名"）
     */
    public static void checkSqlIdentifier(String name, String position) {
        if (!isValidSqlIdentifier(name)) {
            throw new SqlBeanException("非法的" + position + "（仅允许字母、数字、下划线、$、#，且不能以数字开头）：" + name);
        }
    }

    /**
     * 校验 SQL 列引用（列名或 别名.列名），不合法直接抛出异常。
     *
     * @param name     待校验的列引用
     * @param position 位置说明（如 "ORDER BY 列名"）
     */
    public static void checkSqlColumnReference(String name, String position) {
        if (!isValidSqlColumnReference(name)) {
            throw new SqlBeanException("非法的" + position + "（仅允许字母、数字、下划线、$、#，或 别名.列名）：" + name);
        }
    }

    /**
     * 对标识符内部的转义符做加倍处理（标准 SQL 的 {@code "} 与 MySQL 的 {@code `}），
     * 防止标识符内容把包裹引号提前闭合。
     *
     * @param name   标识符名称
     * @param escape 当前方言的标识符转义符
     * @return 内部转义符已加倍的名称
     */
    public static String escapeIdentifier(String name, String escape) {
        if (name == null || escape == null || escape.isEmpty()) {
            return name;
        }
        return name.replace(escape, escape + escape);
    }

    /**
     * 用当前方言的转义符包裹标识符，并把标识符内部的转义符加倍。
     *
     * @param name   标识符名称
     * @param escape 当前方言的标识符转义符
     * @return 形如 {@code "name"} / {@code `name`} 的转义标识符
     */
    public static String quoteIdentifier(String name, String escape) {
        return escape + escapeIdentifier(name, escape) + escape;
    }

    /**
     * 保存SqlTable缓存
     */
    private static final ConcurrentHashMap<Class<?>, SqlTable> sqlTableMap = new ConcurrentHashMap<>();

    /**
     * 获取SqlTable注解
     *
     * @param clazz
     * @return
     */
    public static SqlTable getSqlTable(Class<?> clazz) {
        return sqlTableMap.computeIfAbsent(clazz, key -> {
            SqlTable sqlTable = key.getAnnotation(SqlTable.class);
            if (sqlTable == null) {
                Class<?> superClass = key.getSuperclass();
                if (superClass != null) {
                    do {
                        if (superClass != java.lang.Object.class) {
                            sqlTable = superClass.getAnnotation(SqlTable.class);
                            if (sqlTable != null) {
                                break;
                            }
                            superClass = superClass.getSuperclass();
                        }
                        if (superClass == java.lang.Object.class) {
                            break;
                        }
                    } while (superClass != java.lang.Object.class);
                }
            }
            return sqlTable;
        });
    }

    /**
     * 校验两个SqlTable是否一致
     *
     * @param clazz1
     * @param clazz2
     * @return
     */
    public static boolean sqlTableIsConsistent(Class<?> clazz1, Class<?> clazz2) {
        SqlTable sqlTable = getSqlTable(clazz1);
        SqlTable sqlTable2 = getSqlTable(clazz2);
        if (sqlTable != null && sqlTable2 != null && sqlTable.schema().equals(sqlTable2.schema()) && sqlTable.value().equals(sqlTable2.value())) {
            return true;
        }
        return false;
    }

    /**
     * 根据类名获取表名信息
     *
     * @param clazz
     * @return
     */
    public static Table getTable(Class<?> clazz) {
        SqlTable sqlTable = getSqlTable(clazz);
        if (sqlTable != null) {
            return new Table(sqlTable.schema(), sqlTable.value(), StringUtil.isEmpty(sqlTable.alias()) ? sqlTable.value() : sqlTable.alias());
        }
        String tableName = clazz.getSimpleName();
        return new Table("", tableName, tableName);
    }

    /**
     * 优先根据@SqlBeanJoin注解获取，获取不到则从类获取
     *
     * @param clazz
     * @return
     */
    public static Table getTable(Class<?> clazz, SqlJoin sqlJoin) {
        Table table = new Table();
        if (sqlJoin != null) {
            table.setSchema(sqlJoin.schema());
            table.setName(sqlJoin.table());
            table.setAlias(sqlJoin.tableAlias());
        }
        Table classTable = getTable(clazz);
        if (StringUtil.isEmpty(table.getSchema())) {
            table.setSchema(classTable.getSchema());
        }
        if (StringUtil.isEmpty(table.getName())) {
            table.setName(classTable.getName());
        }
        if (StringUtil.isEmpty(table.getAlias())) {
            table.setAlias(classTable.getAlias());
        }
        if (StringUtil.isEmpty(table.getAlias())) {
            table.setAlias(classTable.getName());
        }
        return table;
    }

    /**
     * 返回带转义表名
     *
     * @param table
     * @param common
     * @return
     */
    public static String getTableName(Table table, Common common) {
        String tableName = getTableName(common, table.getSchema(), table.getName());
        return SqlBeanUtil.isToUpperCase(common) ? tableName.toUpperCase() : tableName;
    }

    /**
     * 返回带schema表名
     *
     * @param schema
     * @param tableName
     * @return
     */
    public static String getTableName(Common common, String schema, String tableName) {
        String escape = getEscape(common);
        if (StringUtil.isNotEmpty(schema)) {
            checkSqlIdentifier(schema, "Schema 名");
            checkSqlIdentifier(tableName, "表名");
            tableName = quoteIdentifier(schema, escape) + SqlConstant.POINT + quoteIdentifier(tableName, escape);
        } else if (StringUtil.isNotEmpty(tableName)) {
            // 表名位置无法使用绑定参数，渲染前兜底校验（覆盖直接修改 Table Bean 的绕过路径）
            checkSqlIdentifier(tableName, "表名");
        }
        return tableName;
    }


    /**
     * 获取Bean字段中实际对于的表字段(加数据库转义符)
     *
     * @param common
     * @param field
     * @param sqlTable
     * @return
     */
    public static String getTableFieldName(Common common, Field field, SqlTable sqlTable) {
        return getTableFieldName(common, getTableFieldName(field, sqlTable));
    }

    /**
     * 获取Bean字段中实际对于的表字段(加数据库转义符)
     *
     * @param common
     * @param name
     * @return
     */
    public static String getTableFieldName(Common common, String name) {
        if (SqlBeanUtil.isToUpperCase(common)) {
            name = name.toUpperCase();
        }
        String escape = SqlBeanUtil.getEscape(common);
        return quoteIdentifier(name, escape);
    }

    /**
     * 获取Bean字段中实际对于的表字段
     *
     * @param field
     * @param sqlTable
     * @return
     */
    public static String getTableFieldName(Field field, SqlTable sqlTable) {
        SqlColumn sqlColumn = field.getAnnotation(SqlColumn.class);
        String name = field.getName();
        if (sqlColumn != null && StringUtil.isNotBlank(sqlColumn.value())) {
            name = sqlColumn.value();
        } else {
            if (sqlTable == null || sqlTable.mapUsToCc()) {
                name = StringUtil.humpToUnderline(name);
            }
        }
        return name;
    }

    /**
     * 获取Bean字段中实际对于的表字段
     *
     * @param field
     * @param table
     * @param sqlTable
     * @return
     */
    public static Column getTableColumn(Field field, Table table, SqlTable sqlTable) {
        return new Column(table.getAlias(), getTableFieldName(field, sqlTable), "");
    }

    /**
     * 获得新的表字段名
     *
     * @param common
     * @param tableAlias
     * @param tableFieldName
     * @return
     */
    public static String getTableFieldFullName(Common common, String tableAlias, String tableFieldName) {
        if (common == null) {
            throw new IllegalArgumentException("common cannot be null");
        }
        if (tableFieldName == null) {
            throw new IllegalArgumentException("tableFieldName cannot be null");
        }
        String escape = getEscape(common);
        StringBuilder fullName = new StringBuilder();
        if (StringUtil.isNotEmpty(tableAlias)) {
            fullName.append(quoteIdentifier(tableAlias, escape));
            fullName.append(SqlConstant.POINT);
        }
        fullName.append(quoteIdentifier(SqlBeanUtil.isToUpperCase(common) ? tableFieldName.toUpperCase() : tableFieldName, escape));
        return fullName.toString();
    }

    /**
     * 获得新的表字段名
     *
     * @param common
     * @param column
     * @return
     */
    public static String getTableFieldFullName(Common common, Column column) {
        if (common == null) {
            throw new IllegalArgumentException("common cannot be null");
        }
        if (column == null) {
            throw new IllegalArgumentException("column cannot be null");
        }
        String escape = getEscape(common);
        StringBuilder fullName = new StringBuilder();
        if (StringUtil.isNotEmpty(column.getTableAlias())) {
            fullName.append(quoteIdentifier(column.getTableAlias(), escape));
            fullName.append(SqlConstant.POINT);
        }
        String name = column.getName(SqlBeanUtil.isToUpperCase(common));
        // nameEscape=false 表示调用方明确传入的是原生 SQL 表达式（如函数/子查询），不做标识符引号包裹
        fullName.append(column.isNameEscape() ? quoteIdentifier(name, escape) : name);
        return fullName.toString();
    }

    /**
     * 获得新的表字段名
     *
     * @param common
     * @param tableAlias
     * @param field
     * @param sqlTable
     * @return
     */
    public static String getTableFieldFullName(Common common, String tableAlias, Field field, SqlTable sqlTable) {
        return getTableFieldFullName(common, tableAlias, getTableFieldName(field, sqlTable));
    }

    /**
     * 返回from的表名包括别名
     *
     * @param schema
     * @param tableName
     * @param tableAlias
     * @param common
     * @return
     */
    public static String fromFullName(String schema, String tableName, String tableAlias, Common common) {
        String escape = SqlBeanUtil.getEscape(common);
        if (StringUtil.isNotEmpty(schema)) {
            checkSqlIdentifier(schema, "Schema 名");
        }
        if (StringUtil.isNotEmpty(tableName)) {
            checkSqlIdentifier(tableName, "表名");
        }
        if (StringUtil.isNotEmpty(tableAlias)) {
            checkSqlIdentifier(tableAlias, "表别名");
        }
        StringBuilder fromSql = new StringBuilder();
        if (SqlBeanUtil.isToUpperCase(common)) {
            tableName = tableName.toUpperCase();
            // 流式 JOIN（仅表名、无 schema）时 schema 为 null，不能直接 toUpperCase
            if (schema != null) {
                schema = schema.toUpperCase();
            }
        }
        if (StringUtil.isNotEmpty(schema)) {
            fromSql.append(schema);
            fromSql.append(SqlConstant.POINT);
        }
        fromSql.append(tableName);
        fromSql.append(SqlConstant.SPACES);
        fromSql.append(quoteIdentifier(tableAlias, escape));
        return fromSql.toString();
    }

    /**
     * 获取id标识字段
     *
     * @param clazz
     * @return
     */
    public static Field getIdField(Class<?> clazz) throws SqlBeanException {
        if (clazz == null) {
            throw new IllegalArgumentException("clazz cannot be null");
        }
        List<Field> fieldList = getBeanAllField(clazz);
        Field idField = null;
        int existId = 0;
        for (Field field : fieldList) {
            SqlId sqlBeanField = field.getAnnotation(SqlId.class);
            if (sqlBeanField != null) {
                idField = field;
                existId++;
            }
            if (existId > 1) {
                throw new SqlBeanException("请正确标识@SqlId注解，id字段只能标识一个，但我们在《" + field.getDeclaringClass().getName() + "》此实体类或其父类找到了不止一处");
            }
        }
        if (existId == 0) {
            throw new SqlBeanException("请检查实体类《" + clazz.getName() + "》的id字段是否正确标识@SqlId注解");
        }
        return idField;
    }

    /**
     * 用数据库生成的自增键值回填 bean 的 @SqlId(type = AUTO) 字段（按索引 1:1 对应）
     * <p>统一使用 JDBC getGeneratedKeys 机制（A 方案），取代原先依赖数据库会话状态的两段式 last_insert_id()。</p>
     *
     * @param clazz 实体类（用于取 @SqlId 字段定义）
     * @param keys  与 bean 顺序一致的生成键列表（无值可为 null）
     * @param beans 待回填的 bean 实例（与 keys 顺序一致）
     */
    /**
     * 实体类的 {@code @SqlId} 是否为数据库自增（{@link IdType#AUTO}）
     * <p>非自增主键（雪花/UUID/ULID/NORMAL）由应用侧生成，无需向 JDBC 请求 generatedKeys；
     * Oracle 等驱动对无自增列的表调用 {@code getGeneratedKeys()} 会返回 ROWID，既无意义还会导致类型转换失败。</p>
     *
     * @param clazz 实体类
     * @return true 表示需要从数据库取回生成的自增主键
     */
    public static boolean isAutoIncrId(Class<?> clazz) {
        Field idField = getIdField(clazz);
        if (idField == null) {
            return false;
        }
        SqlId sqlId = idField.getAnnotation(SqlId.class);
        return sqlId != null && sqlId.type() == IdType.AUTO;
    }

    public static void setAutoIncrId(Class<?> clazz, List<Long> keys, Object... beans) {
        if (keys == null || keys.isEmpty() || beans == null || beans.length == 0) {
            return;
        }
        Field idField = getIdField(clazz);
        if (idField != null && idField.getAnnotation(SqlId.class).type() == IdType.AUTO) {
            for (int i = 0; i < beans.length; i++) {
                if (i >= keys.size()) {
                    break;
                }
                Long value = keys.get(i);
                if (value == null) {
                    continue;
                }
                Object bean = beans[i];
                if (bean == null) {
                    continue;
                }
                Field field = getIdField(bean.getClass());
                if (Number.class.isAssignableFrom(field.getType())) {
                    Object newValue = ReflectUtil.instance().invoke(field.getType(), null, "valueOf", new Class<?>[]{String.class}, new Object[]{value.toString()});
                    ReflectUtil.instance().set(bean.getClass(), bean, field.getName(), newValue);
                }
            }
        }
    }

    /**
     * 获取逻辑删除标识字段
     *
     * @param clazz
     * @return
     */
    public static Field getLogicallyField(Class<?> clazz) throws SqlBeanException {
        if (clazz == null) {
            throw new IllegalArgumentException("clazz cannot be null");
        }
        List<Field> fieldList = getBeanAllField(clazz);
        Field logicallyField = null;
        int existLogicallyField = 0;
        for (Field field : fieldList) {
            SqlLogically sqlLogically = field.getAnnotation(SqlLogically.class);
            if (sqlLogically != null) {
                logicallyField = field;
                existLogicallyField++;
            }
            if (existLogicallyField > 1) {
                throw new SqlBeanException("请正确标识@SqlLogically注解，逻辑删除字段只能标识一个，但我们在'" + field.getDeclaringClass().getName() + "'此实体类或其父类找到了不止一处");
            }
        }
        if (existLogicallyField == 0) {
            throw new SqlBeanException("请检查实体类申明逻辑删除的字段是否正确标识@SqlLogically注解");
        }
        return logicallyField;
    }

    /**
     * 是否使用租户隔离（实体含 @SqlTenantId 字段）
     *
     * @param clazz
     * @return
     */
    public static boolean checkTenant(Class<?> clazz) {
        List<Field> fieldList = getBeanAllField(clazz);
        for (Field field : fieldList) {
            if (field.isAnnotationPresent(SqlTenantId.class)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 获取租户ID标识字段（@SqlTenantId）
     *
     * @param clazz
     * @return
     */
    public static Field getTenantField(Class<?> clazz) throws SqlBeanException {
        List<Field> fieldList = getBeanAllField(clazz);
        Field tenantField = null;
        int existTenantField = 0;
        for (Field field : fieldList) {
            if (field.isAnnotationPresent(SqlTenantId.class)) {
                tenantField = field;
                existTenantField++;
            }
            if (existTenantField > 1) {
                throw new SqlBeanException("请正确标识@SqlTenantId注解，租户字段只能标识一个，但我们在'" + field.getDeclaringClass().getName() + "'此实体类或其父类找到了不止一处");
            }
        }
        return tenantField;
    }

    /**
     * 获取列信息
     *
     * @param sqlBeanMeta
     * @param field
     * @return
     */
    public static ColumnInfo buildColumnInfo(SqlBeanMeta sqlBeanMeta, Field field) {
        return buildColumnInfo(sqlBeanMeta, field, field.getDeclaringClass().getAnnotation(SqlTable.class), field.getAnnotation(SqlColumn.class), field.getDeclaringClass());
    }

    /**
     * 获取列信息
     *
     * @param sqlBeanMeta
     * @param field
     * @param sqlTable
     * @param sqlColumn
     * @param constantClass
     * @return
     */
    public static ColumnInfo buildColumnInfo(SqlBeanMeta sqlBeanMeta, Field field, SqlTable sqlTable, SqlColumn sqlColumn, Class constantClass) {
        String columnName = SqlBeanUtil.getTableFieldName(field, sqlTable);
        ColumnInfo columnInfo = new ColumnInfo();
        columnInfo.setName(SqlBeanUtil.isToUpperCase(sqlBeanMeta) ? columnName.toUpperCase() : columnName);
        //是否主键 是否自增
        SqlId sqlId = field.getAnnotation(SqlId.class);
        columnInfo.setPk(sqlId != null);
        columnInfo.setAutoIncr(sqlId == null ? false : sqlId.type() == IdType.AUTO);
        JdbcType jdbcType;
        if (sqlColumn != null && sqlColumn.type() != JdbcType.NOTHING) {
            jdbcType = sqlColumn.type();
        } else {
            jdbcType = sqlBeanMeta.getDbType().getSqlDialect().getJdbcType(field);
        }
        columnInfo.setType(jdbcType.name());
        if (sqlColumn != null) {
            if (columnInfo.getPk()) {
                columnInfo.setNotnull(true);
            } else {
                columnInfo.setNotnull(sqlColumn.notNull());
            }
        }
        if (sqlColumn != null && sqlColumn.length() != 0) {
            columnInfo.setLength(sqlColumn.length());
            columnInfo.setScale(sqlColumn.scale());
        } else {
            columnInfo.setLength(jdbcType.getLength() > 0 ? jdbcType.getLength() : null);
        }
        if (sqlColumn != null && sqlColumn.scale() != 0) {
            columnInfo.setScale(sqlColumn.scale());
        } else {
            columnInfo.setScale(jdbcType.getScale() > 0 ? jdbcType.getScale() : null);
        }
        if (sqlColumn != null && StringUtil.isNotEmpty(sqlColumn.def())) {
            columnInfo.setDfltValue(sqlColumn.def());
        }
        if (sqlColumn != null && StringUtil.isNotEmpty(sqlColumn.remarks())) {
            columnInfo.setRemarks(sqlColumn.remarks());
        } else {
            columnInfo.setRemarks(SqlBeanUtil.getFiledRemarks(constantClass, columnInfo.getName()));
        }
        return columnInfo;
    }

    /**
     * 比较两个字段信息是否一致
     *
     * @param sqlBeanMeta
     * @param columnInfo
     * @param toColumnInfo
     * @return
     */
    public static List<AlterDifference> columnInfoCompare(SqlBeanMeta sqlBeanMeta, ColumnInfo columnInfo, ColumnInfo toColumnInfo) {
        List<AlterDifference> alterDifferenceList = new ArrayList<>();
        if (!columnInfo.getPk().equals(toColumnInfo.getPk())) {
            alterDifferenceList.add(AlterDifference.PK);
        }
        if (!columnInfo.getName().equals(toColumnInfo.getName())) {
            alterDifferenceList.add(AlterDifference.NAME);
        }
        if (!columnInfo.getType().equalsIgnoreCase(toColumnInfo.getType())) {
            alterDifferenceList.add(AlterDifference.TYPE);
        }
        if (columnInfo.getNotnull() != null && !columnInfo.getNotnull().equals(toColumnInfo.getNotnull())) {
            alterDifferenceList.add(AlterDifference.NOT_NULL);
        }
        if (sqlBeanMeta.getDbType() != DbType.SQLServer) {
            if ((columnInfo.getDfltValue() == null && columnInfo.getDfltValue() != toColumnInfo.getDfltValue()) || (columnInfo.getDfltValue() != null /*&& toColumnInfo.getDfltValue() != null*/ && !columnInfo.getDfltValue().equals(toColumnInfo.getDfltValue()))) {
                alterDifferenceList.add(AlterDifference.DFLT_VALUE);
            }
        }
        if (columnInfo.getLength() != null && !columnInfo.getLength().equals(toColumnInfo.getLength())) {
            //MySql8之后整数类型不支持设置长度
            if (sqlBeanMeta.getDbType() != DbType.MySQL || (sqlBeanMeta.getDbType() == DbType.MySQL && sqlBeanMeta.getDatabaseMajorVersion() < 8) || (sqlBeanMeta.getDbType() == DbType.MySQL && sqlBeanMeta.getDatabaseMajorVersion() >= 8 && !columnInfo.getType().equalsIgnoreCase("tinyint") && !columnInfo.getType().equalsIgnoreCase("smallint") && !columnInfo.getType().equalsIgnoreCase("mediumint") && !columnInfo.getType().equalsIgnoreCase("int") && !columnInfo.getType().equalsIgnoreCase("bigint"))) {
                alterDifferenceList.add(AlterDifference.LENGTH);
            }
        }
        if (columnInfo.getScale() != null && !columnInfo.getScale().equals(toColumnInfo.getScale())) {
            alterDifferenceList.add(AlterDifference.SCALE);
        }
        if (sqlBeanMeta.getDbType() != DbType.SQLite && sqlBeanMeta.getDbType() != DbType.Derby) {
            if (StringUtil.isNotBlank(columnInfo.getRemarks()) && !columnInfo.getRemarks().equals(toColumnInfo.getRemarks())) {
                alterDifferenceList.add(AlterDifference.REMARKS);
            }
        }
        if (sqlBeanMeta.getDbType() == DbType.MySQL || sqlBeanMeta.getDbType() == DbType.MariaDB) {
            if (!columnInfo.getAutoIncr().equals(toColumnInfo.getAutoIncr())) {
                alterDifferenceList.add(AlterDifference.AUTO_INCR);
            }
        }
        return alterDifferenceList;
    }

    /**
     * 是否使用逻辑删除
     *
     * @param clazz
     * @return
     */
    public static boolean checkLogically(Class<?> clazz) {
        List<Field> fieldList = getBeanAllField(clazz);
        for (Field field : fieldList) {
            SqlLogically sqlLogically = field.getAnnotation(SqlLogically.class);
            if (sqlLogically != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * 获取乐观锁标识字段
     *
     * @param clazz
     * @return
     */
    public static Field getVersionField(Class<?> clazz) throws SqlBeanException {
        List<Field> fieldList = getBeanAllField(clazz);
        Field versionField = null;
        int existVersionField = 0;
        for (Field field : fieldList) {
            SqlVersion sqlVersion = field.getAnnotation(SqlVersion.class);
            if (sqlVersion != null) {
                versionField = field;
                existVersionField++;
            }
            if (existVersionField > 1) {
                throw new SqlBeanException("请正确标识SqlVersion注解，version字段只能标识一个，但我们在'" + field.getDeclaringClass().getName() + "'此实体类或其父类找到了不止一处");
            }
        }
        return versionField;
    }

    /**
     * 是否忽略该字段
     *
     * @param field
     * @return
     */
    public static boolean isIgnore(Field field) {
        if (Modifier.isStatic(field.getModifiers())) {
            return true;
        }
        SqlJoin sqlJoin = field.getAnnotation(SqlJoin.class);
        if (sqlJoin != null) {
            return true;
        }
        SqlColumn sqlColumn = field.getAnnotation(SqlColumn.class);
        if (sqlColumn != null) {
            return sqlColumn.ignore();
        }
        return false;
    }

    /**
     * 是否过滤该字段
     *
     * @param filterTableFields
     * @param tableFieldName
     * @return
     */
    public static boolean isFilter(String[] filterTableFields, String tableFieldName) {
        if (filterTableFields != null) {
            for (String filter : filterTableFields) {
                if (tableFieldName.equals(filter)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 是否过滤该字段
     *
     * @param filterColumns
     * @param column
     * @return
     */
    public static boolean isFilter(List<Column> filterColumns, Column column) {
        if (filterColumns != null) {
            for (Column item : filterColumns) {
                if ((StringUtil.isNotBlank(item.getTableAlias()) && column.getTableAlias().equals(item.getTableAlias()) && column.getName().equals(item.getName())) || (StringUtil.isBlank(item.getTableAlias()) && column.getName().equals(item.getName()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 获取该bean所有字段（包括父类）
     *
     * @param clazz
     * @return
     */
    public static List<Field> getBeanAllField(Class<?> clazz) {
        if (clazz == null) {
            return Collections.emptyList();
        }
        List<Field> cached = beanAllFieldCache.get(clazz);
        if (cached != null) {
            return cached;
        }
        List<Field> fieldList = new ArrayList<>();
        Class<?> superClass = clazz.getSuperclass();
        do {
            if (superClass != null && superClass != java.lang.Object.class) {
                fieldList.addAll(Arrays.asList(superClass.getDeclaredFields()));
                superClass = superClass.getSuperclass();
            }
            if (superClass != null && superClass == java.lang.Object.class) {
                break;
            }
        } while (superClass != null && superClass != java.lang.Object.class);
        fieldList.addAll(Arrays.asList(clazz.getDeclaredFields()));
        List<Field> unmodifiable = Collections.unmodifiableList(fieldList);
        beanAllFieldCache.put(clazz, unmodifiable);
        return unmodifiable;
    }

    /**
     * 根据表字段获取java中对应的java字段
     *
     * @param fieldList
     * @param tableFieldName
     * @return
     */
    public static Field getFieldByTableFieldName(List<Field> fieldList, String tableFieldName) {
        Field thisField = null;
        for (Field field : fieldList) {
            SqlColumn sqlColumn = field.getAnnotation(SqlColumn.class);
            if (sqlColumn != null && sqlColumn.value().equals(tableFieldName) || StringUtil.humpToUnderline(field.getName()).equals(tableFieldName) || field.getName().equals(tableFieldName)) {
                thisField = field;
            }
        }
        return thisField;
    }

    /**
     * 返回查询的字段
     *
     * @param clazz
     * @param filterColumns
     * @param columnList
     * @return
     * @throws SqlBeanException
     */
    public static List<Column> getSelectColumns(Class<?> clazz, List<Column> filterColumns, List<Column> columnList) throws SqlBeanException {
        if (clazz == null) {
            return null;
        }
        Set<Column> columnSet = new LinkedHashSet<>();
        SqlTable sqlTable = getSqlTable(clazz);
        Table table = getTable(clazz);
        String tableAlias = table.getAlias();
        List<Field> fieldList = getBeanAllField(clazz);
        for (Field field : fieldList) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            SqlColumn sqlColumn = field.getAnnotation(SqlColumn.class);
            if (sqlColumn != null && sqlColumn.ignore()) {
                continue;
            }
            if (isFilter(filterColumns, getTableColumn(field, table, sqlTable))) {
                continue;
            }
            SqlJoin sqlJoin = field.getAnnotation(SqlJoin.class);
            boolean isBean = !SqlBeanUtil.isBaseType(field.getType());
            if (sqlJoin != null && isBean) {
                Class<?> subBeanClazz = field.getType();
                if (sqlJoin.from() != null && sqlJoin.from() != void.class) {
                    subBeanClazz = sqlJoin.from();
                }
                SqlTable subSqlTable = getSqlTable(subBeanClazz);
                //如果有指定查询的字段
                List<Field> subBeanFieldList = getBeanAllField(subBeanClazz);
                if (sqlJoin.value().length > 0 && !sqlJoin.value()[0].equals("")) {
                    for (String fieldName : sqlJoin.value()) {
                        Field javaField = getFieldByTableFieldName(subBeanFieldList, fieldName);
                        if (javaField == null) {
                            throw new SqlBeanException("该表连接查询的字段未与java字段关联：" + subBeanClazz.getName() + "类中找不到" + fieldName);
                        }
                        //表名、别名优先从@SqlBeanJoin注解中取，如果不存在则从类注解中取，再其次是类名
                        Table subTable = getTable(subBeanClazz, sqlJoin);
                        columnSet.add(new Column(subSqlTable == null ? "" : subTable.getAlias(), fieldName, getColumnAlias(subSqlTable == null ? "" : subTable.getAlias(), javaField.getName())));
                    }
                }
                //没有指定查询的字段则查询所有字段
                else {
                    //表名、别名优先从@SqlBeanJoin注解中取，如果不存在则从类注解中取，再其次是类名
                    Table subTable = getTable(subBeanClazz, sqlJoin);
                    for (Field subBeanField : subBeanFieldList) {
                        if (Modifier.isStatic(subBeanField.getModifiers())) {
                            continue;
                        }
                        SqlColumn subSqlColumn = subBeanField.getAnnotation(SqlColumn.class);
                        if (subSqlColumn != null && subSqlColumn.ignore()) {
                            continue;
                        }
                        if (isFilter(filterColumns, getTableColumn(subBeanField, subTable, subSqlTable))) {
                            continue;
                        }
                        columnSet.add(new Column(subTable.getAlias(), getTableFieldName(subBeanField, subSqlTable), getColumnAlias(subTable.getAlias(), subBeanField.getName())));
                    }
                }
            } else if (sqlJoin != null) {
                //获取SqlBeanJoin 注解中的查询字段
                String tableFieldName = sqlJoin.value()[0];
                if (StringUtil.isEmpty(tableFieldName)) {
                    throw new SqlBeanException("需指定连接查询的字段：@SqlJoin > value = {“xxx”}");
                }
                //可能会连同一个表，但连接条件不一样（这时表需要区分别名），所以查询的字段可能是同一个，但属于不同表别名下，所以用java字段名当sql字段别名不会出错
                String subTableAlias = StringUtil.isEmpty(sqlJoin.tableAlias()) ? sqlJoin.table() : sqlJoin.tableAlias();
                columnSet.add(new Column(subTableAlias, tableFieldName, getColumnAlias(subTableAlias, field.getName())));
            } else if (columnList == null || columnList.size() == 0) {
                columnSet.add(new Column(tableAlias, getTableFieldName(field, sqlTable), field.getName()));
            }
        }
        return new ArrayList<>(columnSet);
    }


    /**
     * 设置表连接
     *
     * @param clazz
     * @return
     */
    public static Map<String, Join> setJoin(Select select, Class<?> clazz) throws SqlBeanException, InstantiationException, IllegalAccessException, NoSuchMethodException, InvocationTargetException {
        SqlTable sqlTable = getSqlTable(clazz);
        List<Field> fieldList = getBeanAllField(clazz);
        Map<String, Join> joinFieldMap = new HashMap<>();
        for (Field field : fieldList) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            SqlJoin sqlJoin = field.getAnnotation(SqlJoin.class);
            if (sqlJoin == null) {
                continue;
            }
            //key是唯一的，作用是为了去重复，因为可能连接相同的表取不同的字段，但连接相同的表，连接条件不同是可以允许的
            String key = null;
            Class<?> subClazz = field.getType();
            Table table = null;
            //如果字段是bean
            boolean isBean = !SqlBeanUtil.isBaseType(field.getType());
            if (isBean) {
                if (sqlJoin.from() != null && sqlJoin.from() != void.class) {
                    subClazz = sqlJoin.from();
                }
                //表名、别名优先从@SqlBeanJoin注解中取，如果不存在则从类注解中取，再其次是类名
                table = getTable(subClazz, sqlJoin);
            }
            Join join = new Join();
            join.setJoinType(sqlJoin.type());
            join.setSchema(table != null ? table.getSchema() : sqlJoin.schema());
            join.setTableName(table != null ? table.getName() : sqlJoin.table());
            join.setTableAlias(table != null ? table.getAlias() : StringUtil.isEmpty(sqlJoin.tableAlias()) ? sqlJoin.table() : sqlJoin.tableAlias());
            // 记录关联实体类，供渲染期行级多租户隔离（ON 子句追加租户过滤）内省 @SqlTenantId 使用
            if (table != null) {
                join.setJoinClass(subClazz);
            }

            //如果指定了条件对象
            if (sqlJoin.on() != null && sqlJoin.on() != void.class) {
                key = Md5Util.encode(sqlJoin.on() + sqlJoin.on().getClassLoader().toString());
                if (joinFieldMap.containsKey(key)) {
                    continue;
                }
                select.addJoin(join);
                JoinOn joinOn;
                //如果是非静态内部类
                if (sqlJoin.on().getEnclosingClass() != null && !Modifier.isStatic(sqlJoin.on().getModifiers())) {
                    Object enclosingInstance = sqlJoin.on().getEnclosingClass().newInstance();
                    Constructor<?> constructor = sqlJoin.on().getDeclaredConstructor(sqlJoin.on().getEnclosingClass());
                    joinOn = (JoinOn) constructor.newInstance(enclosingInstance);
                } else {
                    joinOn = (JoinOn) sqlJoin.on().newInstance();
                }
                Condition condition = new Condition();
                joinOn.on(condition);
                join.on().setDataList(condition.getDataList());
            } else {
                if (!isBean) {
                    key = Md5Util.encode(sqlJoin.table().toLowerCase() + sqlJoin.tableKeyword().toLowerCase() + sqlJoin.mainKeyword().toLowerCase());
                    if (joinFieldMap.containsKey(key)) {
                        continue;
                    }
                    select.addJoin(join);
                    join.on(join.getTableAlias(), sqlJoin.tableKeyword(), new RawValue(SqlBeanUtil.getTableFieldFullName(select, select.getTable().getAlias(), sqlJoin.mainKeyword())));
                } else {
                    String tableKeyword = getTableFieldName(getIdField(subClazz), sqlTable);
                    key = Md5Util.encode(join.getTableName().toLowerCase() + tableKeyword.toLowerCase() + sqlJoin.mainKeyword().toLowerCase());
                    if (joinFieldMap.containsKey(key)) {
                        continue;
                    }
                    select.addJoin(join);
                    join.on(join.getTableAlias(), tableKeyword, new RawValue(SqlBeanUtil.getTableFieldFullName(select, select.getTable().getAlias(), sqlJoin.mainKeyword())));
                }
            }
            joinFieldMap.put(key, join);
        }
        return joinFieldMap;
    }

    /**
     * 获取字段别名
     *
     * @param tableAlias
     * @param fieldName
     * @return
     */
    public static String getColumnAlias(String tableAlias, String fieldName) {
        return tableAlias + SqlConstant.UNDERLINE + fieldName;
    }

    /**
     * 获取处理后的where语句
     *
     * @param common
     * @param where
     * @param args
     * @return
     */
    public static String getCondition(Common common, String where, Object[] args) {
        if (where == null || where.equals("")) {
            return "";
        }
        boolean bindMode = isBindMode(common);
        StringBuilder conditionSql = new StringBuilder();
        int index = 0;
        for (char c : where.toCharArray()) {
            if ('?' == c) {
                Object arg = args[index];
                Object[] objects = null;
                if (arg != null) {
                    if (arg.getClass().isArray()) {
                        objects = (Object[]) arg;
                    } else if (arg instanceof Collection) {
                        objects = ((Collection) arg).toArray();
                    } else {
                        objects = new Object[]{arg};
                    }
                }
                if (bindMode) {
                    // 占位符原样保留：每个参数一个 ?，数组/集合展开成多个 ?，值按顺序进入绑定参数列表
                    if (objects == null) {
                        conditionSql.append(SqlConstant.NULL_VALUE);
                    } else {
                        for (int k = 0; k < objects.length; k++) {
                            if (k > 0) {
                                conditionSql.append(SqlConstant.COMMA);
                            }
                            conditionSql.append(bindValue(common, objects[k], null));
                        }
                    }
                } else {
                    StringBuilder value = new StringBuilder();
                    if (objects != null) {
                        for (Object object : objects) {
                            value.append(getActualValue(common, object));
                            value.append(SqlConstant.COMMA);
                        }
                        value.delete(value.length() - SqlConstant.COMMA.length(), value.length());
                    }
                    conditionSql.append(value);
                }
                index++;
            } else if ('&' == c) {
                conditionSql.append(getColumn(common, args[index]));
                index++;
            } else {
                conditionSql.append(c);
            }
        }
        return conditionSql.toString();
    }

    /**
     * 获取列
     *
     * @param common
     * @param columnObject
     * @return
     */
    public static String getColumn(Common common, Object columnObject) {
        StringBuilder value = new StringBuilder();
        Column column = null;
        if (columnObject instanceof Column) {
            column = (Column) columnObject;
        }
        if (column != null) {
            String escape = getEscape(common);
            if (StringUtil.isNotEmpty(column.getTableAlias())) {
                value.append(quoteIdentifier(column.getTableAlias(), escape));
                value.append(SqlConstant.POINT);
            }
            value.append(column.getName());
        } else {
            value.append(columnObject);
        }
        return value.toString();
    }

    /**
     * 获取实际类型值
     *
     * @param common
     * @param value
     * @return
     */
    public static Object getActualValue(Common common, Object value) {
        if (value instanceof SqlFun) {
            return getSqlFunction(common, (SqlFun) value);
        } else if (value instanceof Column) {
            Column column = (Column) value;
            return getUnaliasedAwareFullName(common, column);
        } else if (value instanceof ColumnFun) {
            Column column = LambdaUtil.getColumn((ColumnFun) value);
            return getUnaliasedAwareFullName(common, column);
        } else if (value instanceof RawValue) {
            Object raw = ((RawValue) value).getValue();
            if (raw instanceof SqlFun) {
                return getSqlFunction(common, (SqlFun) raw);
            }
            return raw;
        }
        return getSqlValue(common, value);
    }

    /**
     * UPDATE / DELETE 的目标表不输出表别名（或仅少量方言输出），其 WHERE / SET 条件中的列引用
     * 必须去掉限定别名，否则会生成 alias.col 指向不存在的别名；BACKUP / COPY 的 FROM 子句
     * 同样只输出源表名、不带表别名。
     */
    private static String getUnaliasedAwareFullName(Common common, Column column) {
        if ((common instanceof Backup || common instanceof Copy
                || common instanceof Update || common instanceof Delete)
                && StringUtil.isNotEmpty(column.getTableAlias())) {
            Column unaliased = new Column("", column.getName(), "", column.isNameEscape());
            return getTableFieldFullName(common, unaliased);
        }
        return getTableFieldFullName(common, column);
    }

    /**
     * 获取实际类型值（强制字面量渲染，不走绑定参数）
     * <p>
     * 用于无法使用占位符的位置：{@code SqlFun} 函数参数（常为语法关键字/单位/格式串，如
     * {@code INTERVAL ? DAY} 在部分方言不被接受）、DDL 默认值等。
     * 值与 SQL 语法仍按方言转义分离，只是交给 SQL 文本而非驱动。
     * </p>
     */
    public static Object getActualValueLiteral(Common common, Object value) {
        if (value instanceof SqlFun) {
            return renderSqlFunction(common, (SqlFun) value);
        } else if (value instanceof Column) {
            Column column = (Column) value;
            return SqlBeanUtil.getTableFieldFullName(common, column);
        } else if (value instanceof ColumnFun) {
            Column column = LambdaUtil.getColumn((ColumnFun) value);
            return SqlBeanUtil.getTableFieldFullName(common, column);
        } else if (value instanceof RawValue) {
            Object raw = ((RawValue) value).getValue();
            if (raw instanceof SqlFun) {
                return renderSqlFunction(common, (SqlFun) raw);
            }
            return raw;
        }
        return getSqlValueLiteral(common, value, null);
    }

    /**
     * 获取Sql函数内容
     *
     * @param common
     * @param sqlFun
     * @return
     */
    public static String getSqlFunction(Common common, SqlFun sqlFun) {
        return renderSqlFunction(common, sqlFun);
    }

    /**
     * 渲染 SqlFun 函数调用。
     * <p>
     * 函数参数一律走字面量渲染（仍按方言转义）：函数参数常是语法关键字/单位/格式串
     * （如 {@code INTERVAL '1' DAY}、{@code ntile(4)}、{@code date_format(x, '%Y-%m-%d')}），
     * 绑定参数只作用于数据值本身，不作用于 SQL 语法位置，避免这些方言不支持占位符。
     * </p>
     */
    private static String renderSqlFunction(Common common, SqlFun sqlFun) {
        // 渲染期方言校验（每次校验；DialectSupport.supports 是 O(1) HashMap 查询，可忽略）
        if (sqlFun.getDialectSupport() != null && common != null && common.getSqlBeanMeta() != null) {
            String checkResult = sqlFun.checkDialect(common.getSqlBeanMeta());
            if (checkResult != null) {
                cn.vonce.sql.enumerate.DialectMode mode = common.getSqlBeanMeta().getDialectMode();
                if (mode == cn.vonce.sql.enumerate.DialectMode.STRICT) {
                    throw sqlFun.buildException(common.getSqlBeanMeta());
                } else if (mode == cn.vonce.sql.enumerate.DialectMode.WARN) {
                    // WARN 模式：输出到 stderr（注：生产环境应通过 SLF4J 输出，但 core 零依赖）
                    System.err.println("[FlexSQL WARN] SqlFun." + checkResult
                            + " 在当前方言 " + common.getSqlBeanMeta().getDbType()
                            + " 不被支持，仍按主方言 SQL 生成（数据库层面可能炸语法错误）。");
                }
                // OFF：放行
            }
        }
        // SQLServer 没有 LENGTH() 函数，对应内置函数为 LEN()，沿用 SqlFun.length 声明时在此映射
        String funName = sqlFun.getFunName();
        if (common != null && common.getSqlBeanMeta() != null
                && common.getSqlBeanMeta().getDbType() == DbType.SQLServer
                && "length".equalsIgnoreCase(funName)) {
            funName = "len";
        }
        // SQLite / Derby 没有 concat() 函数，使用标准字符串连接运算符 ||（两者均支持多参数拼接）
        if (common != null && common.getSqlBeanMeta() != null
                && "concat".equalsIgnoreCase(funName)) {
            DbType funDbType = common.getSqlBeanMeta().getDbType();
            if ((funDbType == DbType.SQLite || funDbType == DbType.Derby)
                    && sqlFun.getValues() != null && sqlFun.getValues().length > 0) {
                StringBuilder concatSb = new StringBuilder();
                concatSb.append(SqlConstant.BEGIN_BRACKET);
                for (int i = 0; i < sqlFun.getValues().length; i++) {
                    if (i > 0) {
                        concatSb.append(" || ");
                    }
                    concatSb.append(getActualValueLiteral(common, sqlFun.getValues()[i]));
                }
                concatSb.append(SqlConstant.END_BRACKET);
                return concatSb.toString();
            }
        }
        StringBuilder fun = new StringBuilder();
        fun.append(funName);
        fun.append(SqlConstant.BEGIN_BRACKET);
        Object[] funValues = sqlFun.getValues();
        if (funValues != null && funValues.length > 0) {
            // 参数分隔符：默认 ", "；CAST/EXTRACT/POSITION 等标准语法用 " "（见 SqlFun#spaceSeparated）
            String separator = sqlFun.getSeparator();
            if (separator == null || separator.isEmpty()) {
                separator = SqlConstant.COMMA;
            }
            for (Object value : funValues) {
                fun.append(getActualValueLiteral(common, value));
                fun.append(separator);
            }
            // 去掉最后一个分隔符：用 setLength 精确截断，避免 ", " 只删逗号、留下尾随空格（如 md5('x' )）
            fun.setLength(fun.length() - separator.length());
        }
        fun.append(SqlConstant.END_BRACKET);
        String windowSpec = getWindowSpec(common, sqlFun);
        if (windowSpec != null) {
            fun.append(windowSpec);
        }
        return fun.toString();
    }

    /**
     * 获取窗口函数 OVER 子句
     *
     * @param common 通用上下文（Select / Update 等）
     * @param sqlFun 函数
     * @return OVER (PARTITION BY ... ORDER BY ... [frame])，非窗口函数返回 null
     */
    public static String getWindowSpec(Common common, SqlFun sqlFun) {
        if (sqlFun == null || !sqlFun.hasWindow()) {
            return null;
        }
        StringBuilder sb = new StringBuilder(SqlConstant.OVER);
        sb.append(SqlConstant.BEGIN_BRACKET);
        boolean hasContent = false;
        if (!sqlFun.getPartitionByList().isEmpty()) {
            sb.append(SqlConstant.PARTITION_BY);
            for (int i = 0; i < sqlFun.getPartitionByList().size(); i++) {
                sb.append(SqlBeanUtil.getTableFieldFullName(common, sqlFun.getPartitionByList().get(i)));
                sb.append(SqlConstant.COMMA);
            }
            sb.deleteCharAt(sb.length() - SqlConstant.COMMA.length());
            hasContent = true;
        }
        if (!sqlFun.getOrderByList().isEmpty()) {
            if (hasContent) {
                sb.append(SqlConstant.SPACES);
            }
            sb.append(SqlConstant.ORDER_BY);
            for (int i = 0; i < sqlFun.getOrderByList().size(); i++) {
                Order order = sqlFun.getOrderByList().get(i);
                sb.append(SqlBeanUtil.getTableFieldFullName(common, order.getColumn()));
                sb.append(SqlConstant.SPACES);
                sb.append(order.getSqlSort().name());
                sb.append(SqlConstant.SPACES);
            }
            // 去除排序部分末尾多余空格
            int len = sb.length();
            while (len > 0 && sb.charAt(len - 1) == ' ') {
                sb.deleteCharAt(len - 1);
                len--;
            }
            hasContent = true;
        }
        if (StringUtil.isNotEmpty(sqlFun.getFrame())) {
            if (hasContent) {
                sb.append(SqlConstant.SPACES);
            }
            sb.append(sqlFun.getFrame());
        }
        sb.append(SqlConstant.END_BRACKET);
        return sb.toString();
    }

    /**
     * 获取处理后的where语句
     *
     * @param common
     * @param where
     * @param bean
     * @return
     */
    public static String getCondition(Common common, String where, Object bean) {
        if (where == null || bean == null) {
            return "";
        }
        String prefix = "${";
        String suffix = "}";
        StringBuilder conditionSql = new StringBuilder(where);
        int startIndex = conditionSql.indexOf(prefix);
        while (startIndex != -1) {
            int endIndex = conditionSql.indexOf(suffix, startIndex + prefix.length());
            if (endIndex != -1) {
                String name = conditionSql.substring(startIndex + prefix.length(), endIndex);
                int nextIndex = endIndex + suffix.length();
                // ${} 模板是原生 SQL 片段拼接（文档标明的 escape hatch），无法确定引号上下文，只能字面量转义
                String value = getSqlValueLiteral(common, ReflectJdkUtil.instance().get(bean.getClass(), bean, name), null);
                conditionSql.replace(startIndex, endIndex + suffix.length(), value);
                nextIndex = startIndex + value.length();
                startIndex = conditionSql.indexOf(prefix, nextIndex);
            } else {
                startIndex = -1;
            }
        }
        return conditionSql.toString();
    }

    /**
     * 获取字段类型
     *
     * @param type
     * @return
     */
    public static WhatType whatType(Class<?> type) {
        if (type == String.class || type == char.class || type == Character.class || type == byte.class || type == Byte.class) {
            return WhatType.STRING_TYPE;
        } else if (type == boolean.class || type == Boolean.class) {
            return WhatType.BOOL_TYPE;
        } else if (type == short.class || type == Short.class || type == int.class || type == Integer.class || type == long.class || type == Long.class || type == float.class || type == Float.class || type == double.class || type == Double.class) {
            return WhatType.VALUE_TYPE;
        }
        return jdk8DateType(type);
    }

    private static WhatType jdk8DateType(Class<?> type) {
        if (isAndroidEnv) {
            if (type == Date.class || type == java.sql.Date.class || type == java.sql.Timestamp.class || type == java.sql.Timestamp.class || type == java.sql.Time.class) {
                return WhatType.DATE_TYPE;
            }
        } else {
            if (type == Date.class || type == java.sql.Date.class || type == java.sql.Timestamp.class || type == java.sql.Timestamp.class || type == java.sql.Time.class || type == java.time.LocalDate.class || type == java.time.LocalTime.class || type == java.time.LocalDateTime.class) {
                return WhatType.DATE_TYPE;
            }
        }
        return WhatType.OBJECT_TYPE;
    }

    /**
     * 获取字段类型
     * <p>
     * 入参来自 {@link #getJdbcType(SqlBeanMeta, java.lang.reflect.Field)}，即「实体字段 + 当前方言」
     * 推断出的列类型。未被本方法识别的常量会落到 {@code default} 的 {@code OBJECT_TYPE}，
     * 该分支按字符串字面量拼接（外层加单引号），因此<b>数值与布尔类型必须在此显式列出</b>，
     * 否则会被拼成 {@code '20'} 这种形式。
     * </p>
     * <p>
     * 曾遗漏 {@code INT}（MySQL / H2 / SQLServer 用此名，与 {@code INTEGER} 并存）、
     * {@code REAL}、{@code NUMBER}（Oracle）、{@code BOOLEAN}（H2 / Hsql），
     * 导致这些字段的整数常量在 MySQL 上以字符串形式参与比较，
     * 可能使索引失效。新增方言映射常量时请同步检查这里。
     * </p>
     *
     * @param jdbcType
     * @return
     */
    public static WhatType whatType(JdbcType jdbcType) {
        WhatType whatType;
        switch (jdbcType) {
            case CHAR:
            case NCHAR:
            case VARCHAR:
            case VARCHAR2:
            case NVARCHAR:
            case TINYTEXT:
            case TEXT:
            case NTEXT:
            case LONGTEXT:
                whatType = WhatType.STRING_TYPE;
                break;
            case DATE:
            case TIME:
            case DATETIME:
            case DATETIME2:
            case TIMESTAMP:
                whatType = WhatType.DATE_TYPE;
                break;
            case BIT:
            case BOOLEAN:
                whatType = WhatType.BOOL_TYPE;
                break;
            case TINYINT:
            case SMALLINT:
            case MEDIUMINT:
            case INT:
            case INTEGER:
            case BIGINT:
            case LONG:
            case NUMBER:
            case YEAR:
            case FLOAT:
            case DOUBLE:
            case REAL:
            case DECIMAL:
            case NUMERIC:
            case MONEY:
            case SMALLMONEY:
                whatType = WhatType.VALUE_TYPE;
                break;
            default:
                whatType = WhatType.OBJECT_TYPE;
                break;
        }
        return whatType;
    }

    /**
     * 该类型是否为基本类型
     *
     * @param type
     * @return
     */
    public static boolean isBaseType(Class<?> type) {
        if (type == String.class || type == char.class || type == Character.class || type == boolean.class || type == Boolean.class || type == byte.class || type == Byte.class || type == short.class || type == Short.class || type == int.class || type == Integer.class || type == long.class || type == Long.class || type == float.class || type == Float.class || type == double.class || type == Double.class || type == Date.class || type == java.sql.Date.class || type == java.sql.Timestamp.class || type == java.sql.Timestamp.class || type == java.sql.Time.class || type == BigDecimal.class || jdk8IsBaseType(type)) {
            return true;
        }
        return false;
    }

    private static boolean jdk8IsBaseType(Class<?> type) {
        if (!isAndroidEnv) {
            return type == java.time.LocalDate.class || type == java.time.LocalTime.class || type == java.time.LocalDateTime.class;
        }
        return false;
    }

    /**
     * 该类型是否为map
     *
     * @param type
     * @return
     */
    public static boolean isMap(Class<?> type) {
        if (type == Map.class || type == HashMap.class) {
            return true;
        }
        return false;
    }

    /**
     * 获取sql实际值(过滤sql注入)
     *
     * @param value
     * @return
     */
    public static String getSqlValue(Common common, Object value) {
        return getSqlValue(common, value, null);
    }

    /**
     * 获取sql实际值
     * <p>
     * 按配置分派：{@link #isBindMode(Common)} 为 true（默认）时返回 JDBC 占位符 {@code ?}
     * 并把真实值按顺序收集到 {@link Common#getBindParams()}；为 false 时返回保留方言转义的字面量。
     * </p>
     *
     * @param common   构建上下文（承载绑定参数）
     * @param value    原始值
     * @param jdbcType 列类型（可空）
     * @return {@code ?} 或已转义的字面量
     */
    public static String getSqlValue(Common common, Object value, JdbcType jdbcType) {
        if (value == null) {
            return SqlConstant.NULL_VALUE;
        }
        if (isBindMode(common)) {
            return bindValue(common, value, jdbcType);
        }
        return getSqlValueLiteral(common, value, jdbcType);
    }

    /**
     * 是否启用绑定参数模式（{@link SqlBeanConfig#getUseBindParam()}，默认 true）
     * <p>
     * 值不再拼进 SQL 文本，而是 {@code ?} + JDBC 绑定参数，从根上消除值注入。
     * common 或 sqlBeanMeta 缺失（如 DDL 辅助调用）时返回 false，退化为字面量渲染。
     * </p>
     *
     * @param common 构建上下文
     * @return true 表示走绑定参数
     */
    public static boolean isBindMode(Common common) {
        if (common == null) {
            return false;
        }
        if (common.getBindMode() != null) {
            return common.getBindMode();
        }
        if (common.getSqlBeanMeta() == null) {
            return false;
        }
        SqlBeanConfig config = common.getSqlBeanMeta().getSqlBeanConfig();
        if (config == null) {
            return true;
        }
        return config.getUseBindParam() == null || config.getUseBindParam();
    }

    /**
     * 嵌套构建（UNION 分支 / 子查询 / CTE 子查询 / 列子查询）继承父级的绑定模式覆盖值
     * <p>
     * 父级被强制字面量（如走 {@code SqlBeanProvider} 旧签名）时，子查询也必须一致，
     * 否则会出现外层全字面量、内层却留下无处安放的占位符。
     * </p>
     */
    public static void inheritBindMode(Common parent, Common child) {
        if (parent != null && child != null && child.getBindMode() == null && parent.getBindMode() != null) {
            child.setBindMode(parent.getBindMode());
        }
    }

    /**
     * 把一个值作为 JDBC 绑定参数收集，返回占位符 {@code ?}
     *
     * @param common   构建上下文，参数收集到其 bindParams
     * @param value    原始值
     * @param jdbcType 列类型（可空，仅用于语义保留）
     * @return 占位符 {@code ?}
     */
    public static String bindValue(Common common, Object value, JdbcType jdbcType) {
        if (value == null) {
            return SqlConstant.NULL_VALUE;
        }
        if (common == null) {
            throw new SqlBeanException("绑定参数模式需要 Common 上下文承载参数，common 不能为 null");
        }
        // PostgreSQL 下 Boolean 字段建表类型是 BIT（JavaMapPostgresqlType.BIT），JDBC 绑定 boolean 会报
        // "bit = boolean"，绑 1/0 也不匹配 bit 列。Boolean 只有 true/false 两个常量、不承载用户输入，
        // 直接沿用字面量（PG 渲染 '1'/'0'，对 BIT 与 BOOLEAN 列都兼容），避免把常量也送进绑定链路。
        if (value instanceof Boolean && common.getSqlBeanMeta() != null
                && common.getSqlBeanMeta().getDbType() == DbType.Postgresql) {
            return getSqlValueLiteral(common, value, jdbcType);
        }
        common.getBindParams().add(toBindValue(common, value));
        // PostgreSQL 不接受把 varchar 参数直接写入 json 列，需要显式转换类型
        if (jdbcType == JdbcType.JSON && common.getSqlBeanMeta() != null
                && common.getSqlBeanMeta().getDbType() == DbType.Postgresql) {
            return "CAST(? AS json)";
        }
        return SqlConstant.PARAM_PLACEHOLDER;
    }

    /**
     * 把原始值转换为交给 JDBC 驱动的绑定值
     * <p>
     * 与字面量渲染保持「同值同义」：
     * <ul>
     *     <li>{@link SqlEnum}：绑定其 {@code code}（与字面量路径取 code 同源）；</li>
     *     <li>Boolean：PostgreSQL / H2 / HSQLDB 列为原生布尔型，直接绑 Boolean；其余方言
     *     （Oracle NUMBER、SQLServer BIT、MySQL TINYINT、DB2/SQLite/Derby SMALLINT 等）绑 1/0，
     *     与字面量路径输出 1/0 一致；</li>
     *     <li>日期：统一转为 {@link java.sql.Timestamp}/{@link java.sql.Date}/{@link java.sql.Time}，
     *     各 JDBC 驱动/Spring 对 java.util.Date 与 java.time 的支持参差不齐，先落成 JDBC 标准类型；</li>
     *     <li>其余按原类型绑定。</li>
     * </ul>
     * </p>
     */
    private static Object toBindValue(Common common, Object value) {
        Object v = value;
        if (v instanceof SqlEnum<?>) {
            v = ((SqlEnum<?>) v).getCode();
            if (v == null) {
                return null;
            }
        }
        DbType dbType = common.getSqlBeanMeta() != null ? common.getSqlBeanMeta().getDbType() : null;
        if (v instanceof Boolean) {
            if (dbType == DbType.Postgresql || dbType == DbType.H2 || dbType == DbType.Hsql) {
                return v;
            }
            return ((Boolean) v) ? 1 : 0;
        }
        if (v instanceof java.sql.Timestamp || v instanceof java.sql.Date || v instanceof java.sql.Time) {
            return v;
        }
        if (v instanceof java.util.Date) {
            return new java.sql.Timestamp(((java.util.Date) v).getTime());
        }
        if (!isAndroidEnv) {
            if (v instanceof java.time.LocalDateTime) {
                return java.sql.Timestamp.valueOf((java.time.LocalDateTime) v);
            }
            if (v instanceof java.time.LocalDate) {
                return java.sql.Date.valueOf((java.time.LocalDate) v);
            }
            if (v instanceof java.time.LocalTime) {
                return java.sql.Time.valueOf((java.time.LocalTime) v);
            }
        }
        return v;
    }

    /**
     * 把嵌套构建（UNION 分支 / 子查询 / CTE 子查询）收集到的绑定参数并入外层上下文
     * <p>
     * 嵌套 SQL 在文本上出现在外层 SQL 的当前位置，因此并入顺序即参数在 SQL 中出现的顺序。
     * 并入后清空嵌套对象的参数列表，避免重复使用。
     * </p>
     *
     * @param target 外层上下文
     * @param source 嵌套构建用的上下文（如 unionSelect / 子查询 Select / CTE 的 select）
     */
    public static void appendBindParams(Common target, Common source) {
        if (target == null || source == null || target == source) {
            return;
        }
        List<Object> sourceParams = source.getBindParams();
        if (!sourceParams.isEmpty()) {
            target.getBindParams().addAll(sourceParams);
            sourceParams.clear();
        }
    }

    /**
     * 字面量渲染（不参数化）：按方言转义后返回可直接拼入 SQL 的字面量
     * <p>
     * 用于：{@link cn.vonce.sql.config.SqlBeanConfig#setUseBindParam(Boolean)} 关闭时的兼容模式；
     * 以及无法使用占位符的位置（DDL 默认值、{@code ${}} 模板、{@code SqlFun} 参数、注释等）。
     * </p>
     *
     * @param common   构建上下文
     * @param value    原始值
     * @param jdbcType 列类型（可空）
     * @return 已完成方言转义的字面量
     */
    public static String getSqlValueLiteral(Common common, Object value, JdbcType jdbcType) {
        if (value == null) {
            return SqlConstant.NULL_VALUE;
        }
        String single_quotation_mark = SqlConstant.SINGLE_QUOTATION_MARK;
        String sqlValue;
        WhatType whatType;
        // 布尔值必须按「值」判定，不能被列类型带偏：Oracle 把 Boolean 映射成 NUMBER、
        // SQLServer 映射成 BIT，若按列类型推断会落到 VALUE_TYPE，value.toString() 得到
        // 裸 false / true。Oracle 21c 的 SQL 里没有 boolean 字面量，直接
        // ORA-00904: "FALSE": 标识符无效（真库实测）。同一个字段在 WHERE 里走的是
        // whatType(Class) -> BOOL_TYPE，渲染成 0/1 是对的，两条路径必须一致。
        // 与下方 SqlEnum 优先取 code 同理：值的真实类型优先于元数据推断。
        if (value instanceof Boolean) {
            whatType = WhatType.BOOL_TYPE;
        } else if (jdbcType == null) {
            whatType = whatType(value.getClass());
        } else {
            whatType = whatType(jdbcType);
        }
        // 方言只取一次：字符串字面量的转义规则完全由它决定
        DbType dbType = common != null && common.getSqlBeanMeta() != null
                ? common.getSqlBeanMeta().getDbType() : null;
        // 实现 SqlEnum 的枚举一律取其 code 作为字面量，优先级高于任何类型推断。
        // 不能只在 default 分支处理：枚举的泛型类型决定了 jdbcType 的推断结果，
        // 进而决定 whatType 走哪个分支，而各方言的映射枚举名并不统一。以 Integer 泛型
        // 枚举为例：
        //   PostgreSQL -> JavaMapPostgresqlType.INTEGER -> JdbcType.INTEGER
        //              -> whatType 命中 VALUE_TYPE -> value.toString() 得到枚举名（如 NORMAL），
        //                 裸拼进 SQL 后报 "column normal does not exist"；
        //   MySQL      -> JavaMapMySqlType.INT -> JdbcType.INT
        //              -> whatType(JdbcType) 的 switch 未列 INT，落到 OBJECT_TYPE，
        //                 于是进 default 分支，那里原有 instanceof SqlEnum 判断恰好取到了 code。
        // 也就是说 MySQL 一直只是碰巧正确。放在这里才能让所有方言得到同一结果。
        if (value instanceof SqlEnum<?>) {
            Object code = ((SqlEnum<?>) value).getCode();
            if (code == null) {
                return SqlConstant.NULL_VALUE;
            }
            // code 为字符串时是字面量，需加引号并转义；其余（数字、布尔等）按数值拼接
            if (code instanceof CharSequence || code instanceof Character) {
                return single_quotation_mark + filterSQLInject(code.toString(), dbType) + single_quotation_mark;
            }
            return code.toString();
        }
        switch (whatType) {
            case VALUE_TYPE:
                if (jdk8DateType(value.getClass()) == WhatType.DATE_TYPE) {
                    sqlValue = DateUtil.unifyDateToTimestamp(value).toString();
                } else {
                    sqlValue = value.toString();
                }
                break;
            case BOOL_TYPE:
                if (dbType == DbType.Postgresql) {
                    sqlValue = Boolean.parseBoolean(value.toString()) ? "'1'" : "'0'";
                } else if (dbType == DbType.H2 || dbType == DbType.Hsql) {
                    sqlValue = Boolean.parseBoolean(value.toString()) ? "true" : "false";
                } else {
                    sqlValue = Boolean.parseBoolean(value.toString()) ? "1" : "0";
                }
                break;
            case DATE_TYPE:
                if (Objects.requireNonNull(common.getSqlBeanMeta().getDbType()) == DbType.Oracle) {
                    sqlValue = "to_timestamp(" + single_quotation_mark + DateUtil.unifyDateToString(value) + single_quotation_mark + ", 'syyyy-mm-dd hh24:mi:ss.ff')";
                } else {
                    sqlValue = single_quotation_mark + DateUtil.unifyDateToString(value) + single_quotation_mark;
                }
                break;
            default:
                if (value instanceof Date) {
                    sqlValue = single_quotation_mark + DateUtil.unifyDateToString(value) + single_quotation_mark;
                } else {
                    sqlValue = single_quotation_mark + filterSQLInject(value.toString(), dbType) + single_quotation_mark;
                }
                break;
        }
        return sqlValue;
    }

    /**
     * 是否使用分页
     *
     * @param select
     * @return
     */
    public static boolean isUsePage(Select select) {
        if (select.getPage() != null && select.getPage().getPagenum() != null && select.getPage().getPagesize() != null) {
            return true;
        }
        return false;
    }

    /**
     * 过滤sql注入（按数据库方言）
     * <p>
     * <b>MySQL / MariaDB</b>：沿用反斜杠转义（{@code '} → {@code \'}、{@code \} → {@code \\}）。
     * 这是历史行为，在默认 sql_mode 下成立。
     * </p>
     * <p>
     * <b>其它方言（PostgreSQL / SQLite / H2 / SQLServer / Oracle / DB2 / Derby / HSQLDB）</b>：
     * 只做 {@code '} → {@code ''}，反斜杠、双引号、控制字符一律不改写。
     * 因为标准 SQL 中反斜杠是普通字符，{@code \'} 不构成转义——字符串会在 {@code \} 后的
     * 那个单引号处提前闭合，剩余内容被当作 SQL 执行（CVE 级注入）。
     * </p>
     * <p>
     * {@code ''} 转义不引入任何新字节，因此对 GBK 等宽字节字符集的注入同样安全；
     * 而 {@code \'} 会引入 {@code 0x5c}，存在被前导字节吞掉的风险。
     * </p>
     *
     * @param str    原始值
     * @param dbType 目标数据库类型，为 null 时按标准 SQL 处理
     * @return 转义后的字面量内容（不含外层引号）
     */
    public static String filterSQLInject(String str, DbType dbType) {
        if (str == null) {
            return "";
        }
        if (dbType == DbType.MySQL || dbType == DbType.MariaDB) {
            return filterSQLInject(str);
        }
        return str.replace("'", "''");
    }

    /**
     * 过滤sql注入
     *
     * @param str
     * @return
     * @deprecated 硬编码 MySQL 反斜杠规则，在 PostgreSQL / SQLite / H2 等标准 SQL 库上会导致注入。
     * 请改用 {@link #filterSQLInject(String, DbType)}。
     */
    @Deprecated
    public static String filterSQLInject(String str) {
        if (str == null) {
            return "";
        }
        // 过滤常见SQL注入字符
        return str.replace("\\", "\\\\")
                  .replace("'", "\\'")
                  .replace("\"", "\\\"")
                  .replace("\0", "\\0")
                  .replace("\n", "\\n")
                  .replace("\r", "\\r")
                  .replace("\t", "\\t")
                  .replace("\b", "\\b")
                  .replace("\u001a", "\\u001a");
    }

    /**
     * 转义 LIKE 模式串中的通配符（绑定参数模式专用：返回的是要绑定的原始模式串，不做 SQL 字面量转义）
     * <p>
     * LIKE 匹配统一用反斜杠作为转义符（调用方附带 {@code ESCAPE '\'} 子句；MySQL / MariaDB 默认转义符即反斜杠）。
     * 用户输入里的 {@code \} 需先自身加倍，否则 {@code \%} 会被当成已转义的百分号；再把 {@code %}、{@code _} 转义成字面量。
     * 绑定模式不涉及 SQL 文本拼接，因此不需要也不应该做引号加倍。
     * </p>
     *
     * @param str 原始用户输入
     * @return 绑定到 LIKE {@code ?} 的模式串（不含首尾 {@code %}）
     */
    public static String escapeLikePattern(String str) {
        if (str == null) {
            return "";
        }
        return str.replace("\\", "\\\\")
                  .replace("%", "\\%")
                  .replace("_", "\\_");
    }

    /**
     * 过滤LIKE查询中的通配符，防止通配符注入（按数据库方言）
     *
     * @param str    原始值
     * @param dbType 目标数据库类型
     * @return 已转义 {@code %}、{@code _} 与单引号的内容
     */
    public static String filterLikeWildcard(String str, DbType dbType) {
        if (str == null) {
            return "";
        }
        if (dbType == DbType.MySQL || dbType == DbType.MariaDB) {
            // MySQL/MariaDB：保持历史行为。反斜杠在这里既是字面量转义符又是 LIKE 默认转义符，
            // filterSQLInject 已把 \ 加倍成 \\，再补 \% 后语义正好是「字面 %」。
            return filterSQLInject(str, dbType).replace("%", "\\%")
                      .replace("_", "\\_");
        }
        // 标准 SQL：反斜杠是普通字符，filterSQLInject 不会改动它；
        // 但 LIKE 模式串里反斜杠是转义前缀（配合 ESCAPE '\'），必须先自身加倍，
        // 否则 C:\temp 会被解析成 "C:" + 转义的 t + "emp"，匹配不到 C:\temp。
        return str.replace("\\", "\\\\")
                  .replace("%", "\\%")
                  .replace("_", "\\_")
                  .replace("'", "''");
    }

    /**
     * 过滤LIKE查询中的通配符，防止通配符注入
     *
     * @param str
     * @return
     * @deprecated 硬编码 MySQL 反斜杠规则，请改用 {@link #filterLikeWildcard(String, DbType)}。
     */
    @Deprecated
    public static String filterLikeWildcard(String str) {
        if (str == null) {
            return "";
        }
        // 先进行SQL注入过滤
        str = filterSQLInject(str);
        // 转义LIKE通配符：% 和 _
        return str.replace("%", "\\%")
                  .replace("_", "\\_");
    }

    /**
     * 获取不同数据库的转义符号
     *
     * @param common
     * @return
     */
    public static String getEscape(Common common) {
        String escape = SqlConstant.DOUBLE_ESCAPE_CHARACTER;
        DbType dbType = common.getSqlBeanMeta().getDbType();
        if (dbType == DbType.MySQL || dbType == DbType.MariaDB) {
            escape = SqlConstant.SINGLE_ESCAPE_CHARACTER;
        }
        return escape;
    }

    /**
     * 是否需要转大写
     *
     * @param common
     * @return
     */
    public static boolean isToUpperCase(Common common) {
        if (common.getSqlBeanMeta().getSqlBeanConfig().getToUpperCase() != null && common.getSqlBeanMeta().getSqlBeanConfig().getToUpperCase()) {
            return true;
        }
        return false;
    }

    /**
     * 是否需要转大写
     *
     * @param sqlBeanMeta
     * @return
     */
    public static boolean isToUpperCase(SqlBeanMeta sqlBeanMeta) {
        if (sqlBeanMeta.getSqlBeanConfig().getToUpperCase() != null && sqlBeanMeta.getSqlBeanConfig().getToUpperCase()) {
            return true;
        }
        return false;
    }

    /**
     * 更新乐观锁版本
     *
     * @param type
     * @param value
     * @return
     */
    public static Object updateVersion(Class<?> type, Object value) {
        if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
            long val = 0;
            if (value != null) {
                val = Long.parseLong(value.toString());
            }
            val += 1;
            if (type == int.class || type == Integer.class) {
                return (int) val;
            }
            return val;
        }
        if (type == Date.class || type == java.sql.Timestamp.class) {
            return new Date();
        }
        return jdk8UpdateVersion(type, value);
    }

    private static Object jdk8UpdateVersion(Class<?> type, Object value) {
        if (!isAndroidEnv) {
            if (type == java.time.LocalDateTime.class) {
                return java.time.LocalDateTime.now();
            }
        }
        return null;
    }

    /**
     * 乐观锁字段是否有效
     *
     * @param type
     * @return
     */
    public static boolean versionEffectiveness(Class<?> type) {
        if (type == int.class || type == Integer.class || type == long.class || type == Long.class || type == Date.class || jdk8VersionEffectiveness(type)) {
            return true;
        }
        return false;
    }

    public static boolean jdk8VersionEffectiveness(Class<?> type) {
        if (!isAndroidEnv) {
            return type == java.time.LocalDateTime.class;
        }
        return false;
    }

    /**
     * 获取object数组
     *
     * @param bean
     * @return
     */
    public static Object[] getObjectArray(Object bean) {
        Object[] objects;
        if (bean.getClass().isArray()) {
            objects = (Object[]) bean;
        } else if (bean instanceof Collection) {
            Collection<Object> list = (Collection<Object>) bean;
            objects = list.toArray();
        } else {
            objects = new Object[]{bean};
        }
        return objects;
    }

    /**
     * 赋予初始值
     *
     * @param type
     * @return
     */
    public static Object assignInitialValue(Class<?> type) {
        if (type == Byte.class || type == byte.class) {
            return Byte.valueOf("0");
        }
        if (type == Short.class || type == short.class) {
            return Short.valueOf("0");
        }
        if (type == Integer.class || type == int.class) {
            return 0;
        }
        if (type == Long.class || type == long.class) {
            return 0L;
        }
        if (type == Float.class || type == float.class) {
            return 0F;
        }
        if (type == Double.class || type == double.class) {
            return 0D;
        }
        if (type == Character.class || type == char.class) {
            return '\u0000';
        }
        if (type == Boolean.class || type == boolean.class) {
            return false;
        }
        if (type == String.class) {
            return "";
        }
        if (type == Date.class) {
            return new Date();
        }
        if (type == Timestamp.class) {
            return new Timestamp(System.currentTimeMillis());
        }
        if (type == BigDecimal.class) {
            return new BigDecimal(0);
        }
        return jdk8AssignInitialValue(type);
    }

    private static Object jdk8AssignInitialValue(Class<?> type) {
        if (!isAndroidEnv) {
            if (type == java.time.LocalDate.class) {
                return java.time.LocalDate.now();
            }
            if (type == java.time.LocalTime.class) {
                return java.time.LocalTime.now();
            }
            if (type == java.time.LocalDateTime.class) {
                return java.time.LocalDateTime.now();
            }
        }
        return null;
    }

    /**
     * 获取类型的默认值
     *
     * @param type
     * @return
     */
    public static Object getDefaultValue(Class<?> type) {
        if (type == byte.class) {
            return Byte.valueOf("0");
        }
        if (type == short.class) {
            return Short.valueOf("0");
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0F;
        }
        if (type == double.class) {
            return 0D;
        }
        if (type == char.class) {
            return '\u0000';
        }
        if (type == boolean.class) {
            return false;
        }
        return null;
    }

    /**
     * 获取转换后的值
     *
     * @param type
     * @param value
     * @return
     */
    public static Object getValueConvert(Class<?> type, Object value) {
        if (type == Byte.class || type == byte.class) {
            return Byte.parseByte(value.toString());
        }
        if (type == Short.class || type == short.class) {
            return Short.parseShort(value.toString());
        }
        if (type == Integer.class || type == int.class) {
            return Integer.parseInt(value.toString());
        }
        if (type == Long.class || type == long.class) {
            return Long.parseLong(value.toString());
        }
        if (type == Float.class || type == float.class) {
            return Float.parseFloat(value.toString());
        }
        if (type == Double.class || type == double.class) {
            return Double.parseDouble(value.toString());
        }
        if (type == Character.class || type == char.class) {
            return value.toString().charAt(0);
        }
        if (type == Boolean.class || type == boolean.class) {
            return Boolean.parseBoolean(value.toString());
        }
        if (type == String.class) {
            return value.toString();
        }
        if (type == Date.class || type == Timestamp.class) {
            return DateUtil.stringToDate(value.toString());
        }
        if (type == BigDecimal.class) {
            return new BigDecimal(value.toString());
        }
        return jdk8DateValueConvert(type, value);
    }

    private static Object jdk8DateValueConvert(Class<?> type, Object value) {
        try {
            Class.forName("android.content.Context");
        } catch (ClassNotFoundException e) {
            if (type == java.time.LocalDate.class) {
                java.time.LocalDateTime localDateTime = DateUtil.strTimeToLocalDateTime(value.toString());
                return localDateTime.toLocalDate();
            }
            if (type == java.time.LocalTime.class) {
                java.time.LocalDateTime localDateTime = DateUtil.strTimeToLocalDateTime(value.toString());
                return localDateTime.toLocalTime();
            }
            if (type == java.time.LocalDateTime.class) {
                return DateUtil.strTimeToLocalDateTime(value.toString());
            }
        }
        return null;
    }

    /**
     * 增加一列
     *
     * @param common
     * @param columnInfo
     * @return
     */
    public static String addColumn(Common common, ColumnInfo columnInfo, String afterColumnName) {
        StringBuilder sql = new StringBuilder();
        JdbcType jdbcType = JdbcType.getType(columnInfo.getType());
        sql.append(getTableFieldName(common, columnInfo.getName()));
        sql.append(SqlConstant.SPACES);
        sql.append(jdbcType.name());
        if (columnInfo.getLength() != null && columnInfo.getLength() > 0) {
            sql.append(SqlConstant.BEGIN_BRACKET);
            //字段长度
            sql.append(columnInfo.getLength());
            if (jdbcType.isFloat()) {
                sql.append(SqlConstant.COMMA);
                sql.append(columnInfo.getScale() == null ? 0 : columnInfo.getScale());
            }
            sql.append(SqlConstant.END_BRACKET);
        }
        //是否自增（按方言生成对应的自增列 DDL）
        if (columnInfo.getAutoIncr() != null && columnInfo.getAutoIncr()) {
            DbType dbType = common.getSqlBeanMeta().getDbType();
            if (dbType == DbType.MySQL || dbType == DbType.MariaDB) {
                sql.append(SqlConstant.SPACES);
                sql.append(SqlConstant.AUTO_INCREMENT);
            } else if (dbType == DbType.SQLite) {
                // SQLite 仅支持 INTEGER PRIMARY KEY AUTOINCREMENT 形式的内联自增主键
                sql.append(SqlConstant.SPACES);
                sql.append("PRIMARY KEY AUTOINCREMENT");
            } else if (dbType == DbType.SQLServer) {
                sql.append(SqlConstant.SPACES);
                sql.append("IDENTITY(1,1)");
            } else {
                // H2 / HSQL / Derby / PostgreSQL(10+) / Oracle(12c+) / DB2 标准 identity 列语法
                sql.append(SqlConstant.SPACES);
                sql.append("GENERATED BY DEFAULT AS IDENTITY");
            }
        }
        //默认值
        if (StringUtil.isNotBlank(columnInfo.getDfltValue())) {
            sql.append(SqlConstant.SPACES);
            sql.append(SqlConstant.DEFAULT);
            sql.append(SqlConstant.SPACES);
            // DDL 默认值不能用占位符（ALTER/CREATE 语句无绑定参数），强制字面量渲染（按方言转义）
            sql.append(SqlBeanUtil.getSqlValueLiteral(common, columnInfo.getDfltValue(), jdbcType));
        }
        //是否为null
        if ((columnInfo.getNotnull() != null && columnInfo.getNotnull()) || columnInfo.getPk()) {
            sql.append(SqlConstant.SPACES);
            sql.append(SqlConstant.NOT_NULL);
        } else if (common instanceof Alter) {
            Alter alter = (Alter) common;
            if (alter.getType() == AlterType.MODIFY && columnInfo.getNotnull() != null && !columnInfo.getNotnull()) {
                sql.append(SqlConstant.SPACES);
                sql.append(SqlConstant.NULL);
            }
        }
        //如果是Mysql或MariaDB
        if (common.getSqlBeanMeta().getDbType() == DbType.MySQL || common.getSqlBeanMeta().getDbType() == DbType.MariaDB) {
            //存在备注
            if (StringUtil.isNotBlank(columnInfo.getRemarks())) {
                sql.append(SqlConstant.SPACES);
                sql.append(SqlConstant.COMMENT);
                sql.append(SqlConstant.SPACES);
                sql.append(SqlConstant.SINGLE_QUOTATION_MARK);
                // MySQL 同样接受 '' 作为字面量内的单引号转义；不转义会让含撇号的注释生成非法 DDL
                sql.append(columnInfo.getRemarks().replace("'", "''"));
                sql.append(SqlConstant.SINGLE_QUOTATION_MARK);
            }
            //存在排序
            if (StringUtil.isNotBlank(afterColumnName)) {
                String escape = SqlBeanUtil.getEscape(common);
                sql.append(SqlConstant.SPACES);
                sql.append(SqlConstant.AFTER);
                sql.append(SqlConstant.SPACES);
                sql.append(escape);
                sql.append(afterColumnName);
                sql.append(escape);
            }
        }
        return sql.toString();
    }

    /**
     * 参数为空抛出异常
     *
     * @param object
     * @param message
     */
    public static void isNull(Object object, String message) {
        if (object == null) {
            throw new IllegalArgumentException(message);
        }
    }

    /**
     * 检查
     */
    public static void check(Common common) {
        isNull(common.getSqlBeanMeta(), "请设置sqlBeanConfig");
        isNull(common.getSqlBeanMeta().getDbType(), "请设置sqlBeanConfig -> dbType");
    }

    /**
     * 获取列字段对象
     *
     * @param field
     * @return Column
     */
    public static Column getColumnByField(Field field, Class<?> clazz) {
        Table table = SqlBeanUtil.getTable(clazz);
        return new Column(table.getAlias(), SqlBeanUtil.getTableFieldName(field, SqlBeanUtil.getSqlTable(field.getDeclaringClass())), "");
    }

    /**
     * 获取列字段对象
     *
     * @param lambda
     * @return Column
     */
    public static Column getColumnByLambda(SerializedLambda lambda) {
        String getter = lambda.getImplMethodName();
        String fieldName = Introspector.decapitalize(getter.replace("get", ""));
        try {
            Class<?> tableClass = Class.forName(lambda.getImplClass().replace("/", "."));
            String methodType = lambda.getInstantiatedMethodType();
            SqlTable sqlTable = SqlBeanUtil.getSqlTable(Class.forName(methodType.substring(methodType.indexOf("(L") + 2, methodType.indexOf(";")).replace("/", ".")));
            String tableAlias = sqlTable != null ? (StringUtil.isNotBlank(sqlTable.alias()) ? sqlTable.alias() : sqlTable.value()) : tableClass.getSimpleName();
            if ("class".equals(fieldName)) {
                return new Column(tableAlias, "*", "", false);
            }
            Field field = tableClass.getDeclaredField(fieldName);
            String columnName = SqlBeanUtil.getTableFieldName(field, sqlTable);
            return new Column(tableAlias, columnName, "");
        } catch (ClassNotFoundException e) {
            throw new SqlBeanException("找不到类：" + e.getMessage());
        } catch (NoSuchFieldException e) {
            logger.warning("找不到字段: " + getter + ", " + e.getMessage());
            throw new SqlBeanException("找不到字段,请检查:" + getter + "方法名与所对应的字段名是否符合标准,如：id字段对应的get方法名应该为getId()");
        }
    }

    /**
     * lambda数组转Column数组
     *
     * @param filterColumns
     * @param <T>
     * @param <R>
     * @return
     */
    public static <T, R> Column[] funToColumn(ColumnFun<T, R>[] filterColumns) {
        Column[] columns = new Column[filterColumns.length];
        for (int i = 0; i < filterColumns.length; i++) {
            columns[i] = LambdaUtil.getColumn(filterColumns[i]);
        }
        return columns;
    }

    /**
     * 复制对象
     *
     * @return
     * @throws IOException
     * @throws ClassNotFoundException
     */
    @SuppressWarnings("unchecked")
    public static <T> T copy(T target) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ObjectOutputStream oos = new ObjectOutputStream(bos);
            oos.writeObject(target);
            ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()));
            return (T) ois.readObject();
        } catch (IOException | ClassNotFoundException e) {
            logger.warning("对象复制失败: " + e.getMessage());
        }
        return null;
    }

    /**
     * 获取泛型类型
     *
     * @param clazz
     * @return
     */
    public static List<Class<?>> getGenericTypeBySuperclass(Class<?> clazz) {
        Type[] typeArray = new Type[]{clazz.getGenericSuperclass()};
        return getGenericType(typeArray);
    }

    /**
     * 获取泛型类型
     *
     * @param clazz
     * @return
     */
    public static List<Class<?>> getGenericTypeByInterfaces(Class<?> clazz) {
        return getGenericType(clazz.getGenericInterfaces());
    }

    /**
     * 获取泛型类型
     *
     * @param typeArray
     * @return
     */
    public static List<Class<?>> getGenericType(Type[] typeArray) {
        List<Class<?>> classes = new ArrayList<>();
        for (Type type : typeArray) {
            if (type instanceof ParameterizedType) {
                Type[] types = ((ParameterizedType) type).getActualTypeArguments();
                for (Type t : types) {
                    Class<?> trueTypeClass = (Class<?>) t;
                    try {
                        classes.add(SqlBeanUtil.class.getClassLoader().loadClass(trueTypeClass.getName()));
                    } catch (ClassNotFoundException e) {
                        logger.fine("Class not found while resolving generic type: " + e.getMessage());
                    }
                }
            }
        }
        return classes;
    }

    /**
     * 获取实体类字段类型
     *
     * @param field
     * @return
     */
    public static Class<?> getEntityClassFieldType(Field field) {
        Class<?> clazz = field.getType();
        if (clazz.isEnum() && SqlEnum.class.isAssignableFrom(clazz)) {
            Type[] typeArray = clazz.getGenericInterfaces();
            clazz = SqlBeanUtil.getGenericType(typeArray).get(0);
            if (clazz == null) {
                throw new SqlBeanException(field.getDeclaringClass().getName() + "实体类中的枚举类字段：" + field.getType().getSimpleName() + "在实现SqlEnum接口时必须指定泛型类型");
            }
            if (!SqlBeanUtil.isBaseType(clazz)) {
                throw new SqlBeanException(field.getDeclaringClass().getName() + "实体类中的枚举类字段：" + field.getType().getSimpleName() + "在实现SqlEnum接口时指定的泛型类型不支持");
            }
        }
        return clazz;
    }

    /**
     * 匹配枚举
     *
     * @param field
     * @param value
     * @return
     */
    public static SqlEnum<?> matchEnum(Field field, Object value) {
        SqlEnum<?>[] sqlEnums = (SqlEnum<?>[]) field.getType().getEnumConstants();
        for (SqlEnum<?> item : sqlEnums) {
            Object code = item.getCode();
            if (code == null ? value == null : code.equals(value)) {
                return item;
            }
            // 不同数据库/驱动对整数列返回的类型不同（Oracle NUMBER 返回 BigDecimal，
            // MySQL 返回 Integer，PG 返回 Long 等），按数值语义比较避免枚举读回为 null
            if (code instanceof Number && value instanceof Number) {
                try {
                    if (new java.math.BigDecimal(code.toString())
                            .compareTo(new java.math.BigDecimal(value.toString())) == 0) {
                        return item;
                    }
                } catch (NumberFormatException ignore) {
                    // 非十进制数值格式，忽略按精确匹配处理
                }
            }
        }
        return null;
    }

    /**
     * 获得实体类对应的常量类
     * <p>常量类由注解处理器生成在 {@code <实体类所在包>.sql} 包下，顶层类为 {@code User$}，
     * 嵌套类会把嵌套层级用下划线拍平为 {@code Outer_Inner$}（见 {@code SqlConstantProcessor}）。</p>
     *
     * @param clazz
     * @return
     * @throws ClassNotFoundException
     */
    public static Class<?> getConstantClass(Class<?> clazz) {
        // 收集嵌套层级上的简单类名，如 Outer.Inner → [Outer, Inner]
        List<String> simpleNames = new ArrayList<>();
        Class<?> current = clazz;
        while (current != null) {
            simpleNames.add(current.getSimpleName());
            current = current.getEnclosingClass();
        }
        Collections.reverse(simpleNames);
        StringBuilder constantClassName = new StringBuilder();
        Package clazzPackage = clazz.getPackage();
        if (clazzPackage != null && StringUtil.isNotEmpty(clazzPackage.getName())) {
            constantClassName.append(clazzPackage.getName()).append(".");
        }
        constantClassName.append("sql.").append(String.join("_", simpleNames)).append("$");
        try {
            return Class.forName(constantClassName.toString());
        } catch (ClassNotFoundException e) {
            logger.warning("ClassNotFoundException [" + e.getMessage() + "]");
        }
        return null;
    }

    /**
     * 获取实体类常量类中的备注
     *
     * @param constantClass
     * @return
     */
    public static String getBeanRemarks(Class<?> constantClass) {
        if (constantClass == null) {
            return "";
        }
        try {
            return (String) constantClass.getField("_remarks").get(null);
        } catch (NoSuchFieldException e) {
            logger.warning("NoSuchFieldException [" + e.getMessage() + "]");
        } catch (IllegalAccessException e) {
            logger.warning("IllegalAccessException [" + e.getMessage() + "]");
        }
        return "";
    }

    /**
     * 获取实体类常量类中的字段备注
     *
     * @param constantClass
     * @param fieldName
     * @return
     */
    public static String getFiledRemarks(Class<?> constantClass, String fieldName) {
        if (constantClass == null || StringUtil.isEmpty(fieldName)) {
            return "";
        }
        try {
            return ((Column) constantClass.getField(fieldName + "$").get(null)).getRemarks();
        } catch (IllegalAccessException e) {
            logger.warning("IllegalAccessException [" + e.getMessage() + "]");
        } catch (NoSuchFieldException e) {
            logger.warning("NoSuchFieldException [" + e.getMessage() + "]");
        }
        return "";
    }

    /**
     * 获取字段的JdbcType
     *
     * @param sqlBeanMeta
     * @param field
     * @return
     */
    public static JdbcType getJdbcType(SqlBeanMeta sqlBeanMeta, Field field) {
        SqlColumn sqlColumn = field.getAnnotation(SqlColumn.class);
        if (sqlColumn != null && sqlColumn.type() != JdbcType.NOTHING) {
            return sqlColumn.type();
        }
        return sqlBeanMeta.getDbType().getSqlDialect().getJdbcType(field);
    }

    /**
     * 获取JSON字符串
     *
     * @param sqlJSON
     * @param value
     * @return
     */
    public static String getJSONValue(SqlJSON sqlJSON, Object value) {
        JSONConvert jsonConvert = null;
        if (sqlJSON != null && sqlJSON.convert() != JSONConvert.class && sqlJSON.convert() != JSONConvertImpl.class) {
            try {
                jsonConvert = sqlJSON.convert().getDeclaredConstructor().newInstance();
            } catch (InstantiationException e) {
                logger.warning("JSON转换器实例化失败: " + e.getMessage());
            } catch (IllegalAccessException | NoSuchMethodException e) {
                logger.warning("JSON转换器访问失败: " + e.getMessage());
            } catch (InvocationTargetException e) {
                logger.warning("JSON转换器调用失败: " + e.getMessage());
            }
        } else {
            jsonConvert = new JSONConvertImpl();
        }
        if (value == null) {
            return null;
        }
        return jsonConvert.toJSONString(value);
    }

    /**
     * 将JSON字符串转换为实体类
     *
     * @param convert
     * @param json
     * @param field
     * @return
     */
    public static Object convertJSON(JSONConvert convert, String json, Field field) {
        if (StringUtil.isEmpty(json)) {
            return null;
        }
        if (json.trim().startsWith("[") && json.trim().endsWith("]")) {
            if (field.getType().isArray()) {
                return convertArray(convert.parseArray(json, field.getType().getComponentType()).toArray(), field.getType().getComponentType());
            } else {
                Type genericType = field.getGenericType();
                if (genericType instanceof ParameterizedType) {
                    ParameterizedType pt = (ParameterizedType) genericType;
                    for (Type typeArg : pt.getActualTypeArguments()) {
                        return convert.parseArray(json, (Class) typeArg);
                    }
                }
            }
            return convert.parse(json);
        } else if (json.trim().startsWith("{") && json.trim().endsWith("}")) {
            return convert.parseObject(json, field.getType());
        }
        return null;
    }

    /**
     * 转换数组类型
     *
     * @param array
     * @param targetType
     * @return
     */
    public static Object convertArray(Object array, Class<?> targetType) {
        if (!array.getClass().isArray()) return array;
        int length = Array.getLength(array);
        Object result = Array.newInstance(targetType, length);
        for (int i = 0; i < length; i++) {
            Object element = Array.get(array, i);
            Array.set(result, i, element != null ?
                    String.valueOf(element) : null);
        }
        return result;
    }


    /**
     * 将条件转换为Wrapper
     *
     * @param dataList
     * @return
     */
    public static Wrapper conditionDataToWrapper(List<ConditionData> dataList) {
        Wrapper wrapper = new Wrapper();
        for (ConditionData data : dataList) {
            Object itemData = data.getItem();
            if (itemData instanceof ConditionInfo) {
                ConditionInfo conditionInfo = (ConditionInfo) itemData;
                conditionInfo.setSqlLogic(data.getSqlLogic());
                wrapper.and(new Cond(conditionInfo));
            } else {
                List<ConditionData> subDataList = (List<ConditionData>) itemData;
                if (!dataList.isEmpty()) {
                    wrapper.and(conditionDataToWrapper(subDataList));
                }
            }
        }
        return wrapper;
    }

}
