package cn.vonce.sql.security;

import cn.vonce.sql.bean.Select;
import cn.vonce.sql.bean.Update;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.model.PlainUser;
import cn.vonce.sql.provider.SqlBeanProvider;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * A/B 对照工具：把「同一组输入」在各方言下生成的 SQL 全量导出，用于 diff 修复前后的输出。
 *
 * <p>只使用 {@code SqlBeanProvider} 的公开方法，因此同一份代码在修复前/后都能编译，
 * 这是能做逐字节对比的前提。</p>
 *
 * <p>类名不带 Test 后缀，因此不会进入默认测试集（本类只导出快照，不做断言）。
 * 需要时显式运行：{@code mvn -o -pl flexsql-core test -Dtest=SqlAbDumpTool -DabOut=target/ab-xxx.txt}</p>
 */
public class SqlAbDumpTool {

    private static final DbType[] DIALECTS = {
            DbType.MySQL, DbType.MariaDB, DbType.Postgresql, DbType.SQLite, DbType.H2,
            DbType.Hsql, DbType.Derby, DbType.Oracle, DbType.SQLServer, DbType.DB2
    };

    private static final String PAYLOAD_EQ = "x' OR 1=1) --";
    private static final String PAYLOAD_UPDATE = "x', role = upper(role) --";

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    private static Select select(DbType dbType) {
        Select select = new Select();
        select.setBeanClass(PlainUser.class);
        select.setSqlBeanMeta(meta(dbType));
        return select;
    }

    private static void add(List<String> out, DbType dbType, String label, String sql) {
        out.add(dbType + " | " + label + " | " + sql);
    }

    @Test
    public void dump() throws IOException {
        String out = System.getProperty("abOut", "target/ab-dump.txt");
        List<String> lines = new ArrayList<>();
        for (DbType dbType : DIALECTS) {
            SqlBeanMeta m = meta(dbType);

            Select eq = select(dbType);
            eq.where().eq("name", PAYLOAD_EQ);
            add(lines, dbType, "eq-payload", SqlBeanProvider.selectSql(m, PlainUser.class, null, eq));

            Select plain = select(dbType);
            plain.where().eq("name", "O'Reilly");
            add(lines, dbType, "eq-quote", SqlBeanProvider.selectSql(m, PlainUser.class, null, plain));

            Select bs = select(dbType);
            bs.where().eq("name", "C:\\temp\\a");
            add(lines, dbType, "eq-backslash", SqlBeanProvider.selectSql(m, PlainUser.class, null, bs));

            Select like = select(dbType);
            like.where().like("name", "50%_off");
            add(lines, dbType, "like-wildcard", SqlBeanProvider.selectSql(m, PlainUser.class, null, like));

            Select likeBs = select(dbType);
            likeBs.where().like("name", "C:\\temp\\a");
            add(lines, dbType, "like-backslash", SqlBeanProvider.selectSql(m, PlainUser.class, null, likeBs));

            Select likeL = select(dbType);
            likeL.where().likeL("name", "it's");
            add(lines, dbType, "likeL-quote", SqlBeanProvider.selectSql(m, PlainUser.class, null, likeL));

            Select notLike = select(dbType);
            notLike.where().notLike("name", "100%");
            add(lines, dbType, "notLike", SqlBeanProvider.selectSql(m, PlainUser.class, null, notLike));

            add(lines, dbType, "where-placeholder", SqlBeanProvider.selectBySql(
                    m, PlainUser.class, null, null, "name = ?", PAYLOAD_EQ));

            Update<PlainUser> update = new Update<>();
            update.setBeanClass(PlainUser.class);
            update.set("name", PAYLOAD_UPDATE);
            update.where().eq("id", 2);
            add(lines, dbType, "update-payload", SqlBeanProvider.updateSql(m, PlainUser.class, update, false));
        }
        Path path = Paths.get(out);
        Files.createDirectories(path.toAbsolutePath().getParent());
        Files.write(path, lines, StandardCharsets.UTF_8);
        System.out.println("[AB] 已写出 " + lines.size() + " 条到 " + path.toAbsolutePath());
        for (String line : lines) {
            System.out.println("[AB] " + line);
        }
    }
}
