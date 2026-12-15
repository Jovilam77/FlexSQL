package cn.vonce.sql.android.helper;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;
import cn.vonce.sql.android.mapper.RowMapper;
import cn.vonce.sql.mapper.ResultSetDelegate;

/**
 * SQLite 执行sql模板
 *
 * @author Jovi
 */
public class SQLiteTemplate {

    private SQLiteDatabase db;

    public SQLiteTemplate(SQLiteDatabase db) {
        this.db = db;
    }

    /**
     * 查询某个对象列表
     *
     * @param sql
     * @param rowMapper
     * @param <T>
     * @return
     */
    public <T> List<T> query(String sql, RowMapper<T> rowMapper) {
        return query(sql, null, rowMapper);
    }

    /**
     * 查询某个对象列表（带绑定参数）
     *
     * @param sql
     * @param bindArgs 绑定参数（按 ? 顺序）
     * @param rowMapper
     * @param <T>
     * @return
     */
    public <T> List<T> query(String sql, Object[] bindArgs, RowMapper<T> rowMapper) {
        List<T> list = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(sql, toStringArgs(bindArgs));
            Log.d("flexsql", "query: " + sql + " bindArgs: " + (bindArgs == null ? 0 : bindArgs.length));
            if (cursor != null && cursor.getCount() > 0) {
                ResultSetDelegate<Cursor> resultSetDelegate = new ResultSetDelegate<>(cursor);
                for (int i = 0; i < cursor.getCount(); i++) {
                    cursor.moveToPosition(i);
                    list.add(rowMapper.mapRow(resultSetDelegate, i));
                }
            }
        } catch (Exception e) {
            Log.e("flexsql", "query error: " + e.getMessage(), e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    /**
     * 查询返回某个对象类型
     *
     * @param sql
     * @param rowMapper
     * @param <T>
     * @return
     */
    public <T> T queryForObject(String sql, RowMapper<T> rowMapper) {
        return queryForObject(sql, null, rowMapper);
    }

    /**
     * 查询返回某个对象类型（带绑定参数）
     *
     * @param sql
     * @param bindArgs 绑定参数（按 ? 顺序）
     * @param rowMapper
     * @param <T>
     * @return
     */
    public <T> T queryForObject(String sql, Object[] bindArgs, RowMapper<T> rowMapper) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(sql, toStringArgs(bindArgs));
            Log.d("flexsql", "queryForObject: " + sql + " bindArgs: " + (bindArgs == null ? 0 : bindArgs.length));
            if (cursor != null && cursor.getCount() > 0) {
                cursor.moveToFirst();
                return rowMapper.mapRow(new ResultSetDelegate<>(cursor), 0);
            }
            return null;
        } catch (Exception e) {
            Log.e("flexsql", "queryForObject error: " + e.getMessage(), e);
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    /**
     * insert，返回新插入行的 rowid（自增主键）
     *
     * @param sql
     * @return 新插入行的 rowid；出错返回 -1
     */
    public long insert(final String sql) {
        return insert(sql, null);
    }

    /**
     * insert（带绑定参数），返回新插入行的 rowid（自增主键）
     *
     * @param sql
     * @param bindArgs 绑定参数（按 ? 顺序）
     * @return 新插入行的 rowid；出错返回 -1
     */
    public long insert(final String sql, Object[] bindArgs) {
        Log.d("flexsql", "insertSQL: " + sql + " bindArgs: " + (bindArgs == null ? 0 : bindArgs.length));
        SQLiteStatement statement = db.compileStatement(sql);
        try {
            bindArgs(statement, bindArgs);
            return statement.executeInsert();
        } finally {
            statement.close();
        }
    }

    /**
     * update
     *
     * @param sql
     * @return
     */
    public int update(final String sql) {
        return update(sql, null);
    }

    /**
     * update（带绑定参数）
     *
     * @param sql
     * @param bindArgs 绑定参数（按 ? 顺序）
     * @return
     */
    public int update(final String sql, Object[] bindArgs) {
        Log.d("flexsql", "updateSQL: " + sql + " bindArgs: " + (bindArgs == null ? 0 : bindArgs.length));
        SQLiteStatement statement = db.compileStatement(sql);
        try {
            bindArgs(statement, bindArgs);
            return statement.executeUpdateDelete();
        } finally {
            statement.close();
        }
    }

    /**
     * 执行sql 无返回
     *
     * @param sql
     */
    public void execSQL(final String sql) {
        execSQL(sql, null);
    }

    /**
     * 执行sql 无返回（带绑定参数）
     *
     * @param sql
     * @param bindArgs 绑定参数（按 ? 顺序）
     */
    public void execSQL(final String sql, Object[] bindArgs) {
        Log.d("flexsql", "execSQL: " + sql + " bindArgs: " + (bindArgs == null ? 0 : bindArgs.length));
        if (bindArgs == null || bindArgs.length == 0) {
            db.execSQL(sql);
        } else {
            db.execSQL(sql, bindArgs);
        }
    }

    /**
     * Android 的 rawQuery 仅支持 String[] 形式的选择参数，这里统一转为字符串交给 SQLite 类型亲和性比较。
     * 数值 / 布尔（已按方言折算为 0/1）/ 日期均以 String.valueOf 转换。
     */
    private static String[] toStringArgs(Object[] bindArgs) {
        if (bindArgs == null || bindArgs.length == 0) {
            return null;
        }
        String[] args = new String[bindArgs.length];
        for (int i = 0; i < bindArgs.length; i++) {
            args[i] = bindArgs[i] == null ? null : String.valueOf(bindArgs[i]);
        }
        return args;
    }

    /**
     * 按类型把绑定参数设置到 SQLiteStatement（索引从 1 开始）
     */
    private static void bindArgs(SQLiteStatement statement, Object[] bindArgs) {
        if (bindArgs == null) {
            return;
        }
        for (int i = 0; i < bindArgs.length; i++) {
            int index = i + 1;
            Object value = bindArgs[i];
            if (value == null) {
                statement.bindNull(index);
            } else if (value instanceof byte[]) {
                statement.bindBlob(index, (byte[]) value);
            } else if (value instanceof Boolean) {
                statement.bindLong(index, (Boolean) value ? 1L : 0L);
            } else if (value instanceof Float || value instanceof Double) {
                statement.bindDouble(index, ((Number) value).doubleValue());
            } else if (value instanceof Number) {
                statement.bindLong(index, ((Number) value).longValue());
            } else {
                statement.bindString(index, String.valueOf(value));
            }
        }
    }

}
