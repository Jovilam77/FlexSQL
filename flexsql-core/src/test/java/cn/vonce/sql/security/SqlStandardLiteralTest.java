package cn.vonce.sql.security;

import cn.vonce.sql.bean.Select;
import cn.vonce.sql.config.SqlBeanConfig;
import cn.vonce.sql.config.SqlBeanMeta;
import cn.vonce.sql.enumerate.DbType;
import cn.vonce.sql.uitls.SqlBeanUtil;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 基于 SQL 标准文法校验字符串字面量，不依赖任何数据库。
 *
 * <p><b>依据（ISO/IEC 9075-2:2016 §5.3 &lt;literal&gt;）：</b></p>
 * <pre>
 *   &lt;character string literal&gt; ::= &lt;quote&gt; [ &lt;character representation&gt;... ] &lt;quote&gt;
 *   &lt;quote&gt; ::= '
 *   &lt;character representation&gt; ::= &lt;nonquote character&gt; | &lt;quote symbol&gt;
 *   &lt;quote symbol&gt; ::= &lt;quote&gt; &lt;quote&gt;
 * </pre>
 * <p>推论：字面量内唯一能表示单引号的方式是两个连续单引号；<b>反斜杠是普通字符
 * （&lt;nonquote character&gt;），不具有转义含义</b>。PostgreSQL / SQLite / H2 / Oracle /
 * SQL Server / DB2 / Derby / HSQLDB 均遵循这一规则（PG 自 9.1 起默认
 * {@code standard_conforming_strings = on}）。</p>
 *
 * <p>MySQL/MariaDB 是扩展：{@code \} 在字面量内为转义前缀（MySQL 8.0 Reference Manual
 * §9.1.1 String Literals），因此另用一套词法规则校验。</p>
 *
 * <p><b>本类的价值</b>：真库测试只能覆盖装了驱动的方言，而且「能跑」不代表「解析正确」。
 * 这里直接用文法断言「整个 payload 必须落在一个字面量 token 内，且内容与输入逐字符相等」，
 * 这才是「没有逃逸成 SQL」的充分证据。</p>
 */
public class SqlStandardLiteralTest {

    /** 采用标准 SQL 引号规则的方言 */
    private static final DbType[] STANDARD_SQL = {
            DbType.Postgresql, DbType.SQLite, DbType.H2, DbType.Hsql,
            DbType.Derby, DbType.Oracle, DbType.SQLServer, DbType.DB2
    };

    /**
     * 覆盖各类逃逸手法的 payload。
     * 前两个来自外部报告，其余为扩展用例（多引号、纯反斜杠、反斜杠+引号、注释、LIKE 通配符、换行）。
     */
    private static final String[] PAYLOADS = {
            "x' OR 1=1) --",
            "x', role = upper(role) --",
            "O'Reilly",
            "''",
            "'''",
            "\\",
            "\\'",
            "a\\\\' OR '1'='1",
            "'; DROP TABLE t_user; --",
            "x' UNION SELECT id, name FROM t_user --",
            "50%_off\\",
            "C:\\temp\\a",
            "a\nb",
            "'; SELECT 1; --'",
    };

    private static SqlBeanMeta meta(DbType dbType) {
        SqlBeanMeta meta = new SqlBeanMeta();
        SqlBeanConfig config = new SqlBeanConfig();
        config.setToUpperCase(false);
        // 本测试断言字面量渲染（转义/类型分类/条件位置），显式关闭绑定参数；绑定模式由 SqlBindParamTest 覆盖
        config.setUseBindParam(false);
        meta.setDbType(dbType);
        meta.setSqlBeanConfig(config);
        return meta;
    }

    private static Select select(DbType dbType) {
        Select select = new Select();
        select.setSqlBeanMeta(meta(dbType));
        return select;
    }

    // ==================== 词法分析器 ====================

    /** 解析结果：字面量的值 + 右引号之后的位置 */
    private static final class Lit {
        final String value;
        final int end;

        Lit(String value, int end) {
            this.value = value;
            this.end = end;
        }
    }

    /**
     * 按 SQL 标准文法解析从 pos 开始的字符串字面量。
     * 只认 {@code ''} 作为转义，反斜杠原样收进值里——这正是标准的要求。
     */
    private static Lit lexStandard(String sql, int pos) {
        assertTrue("字面量必须以单引号开头：" + sql, sql.charAt(pos) == '\'');
        StringBuilder value = new StringBuilder();
        int i = pos + 1;
        while (i < sql.length()) {
            char c = sql.charAt(i);
            if (c == '\'') {
                // <quote symbol> ::= <quote> <quote>，两个连续引号表示一个字面引号
                if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                    value.append('\'');
                    i += 2;
                    continue;
                }
                // 单个引号 = 字面量结束
                return new Lit(value.toString(), i + 1);
            }
            value.append(c);
            i++;
        }
        throw new AssertionError("字面量未闭合，输入非法：" + sql.substring(pos));
    }

    /**
     * 按 MySQL 词法解析字符串字面量（MySQL 8.0 Reference Manual §9.1.1）。
     * MySQL 同时接受 {@code ''} 与 {@code \'} 两种写法，且 {@code \%}、{@code \_} 会保留反斜杠供 LIKE 使用。
     */
    private static Lit lexMySql(String sql, int pos) {
        assertTrue("字面量必须以单引号开头：" + sql, sql.charAt(pos) == '\'');
        StringBuilder value = new StringBuilder();
        int i = pos + 1;
        while (i < sql.length()) {
            char c = sql.charAt(i);
            if (c == '\\') {
                char n = sql.charAt(i + 1);
                switch (n) {
                    case '0':
                        value.append('\0');
                        break;
                    case 'b':
                        value.append('\b');
                        break;
                    case 'n':
                        value.append('\n');
                        break;
                    case 'r':
                        value.append('\r');
                        break;
                    case 't':
                        value.append('\t');
                        break;
                    case 'Z':
                        value.append('\u001a');
                        break;
                    case '%':
                        value.append("\\%");
                        break;
                    case '_':
                        value.append("\\_");
                        break;
                    case '\'':
                        value.append('\'');
                        break;
                    case '"':
                        value.append('"');
                        break;
                    case '\\':
                        value.append('\\');
                        break;
                    default:
                        // MySQL 对未知转义序列丢弃反斜杠
                        value.append(n);
                        break;
                }
                i += 2;
                continue;
            }
            if (c == '\'') {
                if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                    value.append('\'');
                    i += 2;
                    continue;
                }
                return new Lit(value.toString(), i + 1);
            }
            value.append(c);
            i++;
        }
        throw new AssertionError("字面量未闭合，输入非法：" + sql.substring(pos));
    }

    /** 修复前的转义实现（1.7.2 及更早），仅用于反向对照 */
    private static String legacyEscape(String str) {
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

    // ==================== 标准 SQL 方言 ====================

    /**
     * 核心断言：payload 生成的整个字面量必须是一个 token，且内容与输入逐字符相等。
     * 只要 end != literal.length()，就说明字面量提前闭合、剩余部分会作为 SQL 执行。
     */
    @Test
    public void standardDialects_payloadStaysInsideOneLiteral() {
        for (DbType dbType : STANDARD_SQL) {
            for (String payload : PAYLOADS) {
                String literal = SqlBeanUtil.getSqlValue(select(dbType), payload);
                Lit lit = lexStandard(literal, 0);
                assertEquals(dbType + " 字面量提前闭合，剩余内容会作为 SQL 执行：" + literal,
                        literal.length(), lit.end);
                assertEquals(dbType + " 字面量内容与输入不一致：" + literal,
                        payload, lit.value);
            }
        }
    }

    /**
     * 反向对照：旧实现生成的 SQL 在同一套标准文法下必须被判为「提前闭合」。
     * 如果这条测试失败，说明我的词法分析器写错了，上面那条「全绿」也就没有意义。
     */
    @Test
    public void legacyImplementation_breaksOutUnderStandardGrammar() {
        String payload = "x' OR 1=1) --";
        String legacyLiteral = "'" + legacyEscape(payload) + "'";

        Lit lit = lexStandard(legacyLiteral, 0);
        assertTrue("旧实现必须在 payload 的单引号处提前闭合：" + legacyLiteral,
                lit.end < legacyLiteral.length());
        assertFalse("提前闭合后剩余内容不应为空", lit.end == legacyLiteral.length());
        String remaining = legacyLiteral.substring(lit.end);
        assertTrue("剩余内容包含可执行的 SQL 片段：" + remaining,
                remaining.contains("OR 1=1"));
        System.out.println("[反向对照] 旧实现字面量 = " + legacyLiteral
                + " → 解析出 " + lit.value + "，剩余 " + remaining);
    }

    /** 所有标准方言必须输出同一种字面量形态（避免方言分支写漏） */
    @Test
    public void standardDialects_produceIdenticalLiteral() {
        String payload = "x' OR 1=1) --";
        String expected = SqlBeanUtil.getSqlValue(select(DbType.H2), payload);
        assertEquals("'x'' OR 1=1) --'", expected);
        for (DbType dbType : STANDARD_SQL) {
            assertEquals(dbType + " 的字面量形态应与其它标准方言一致",
                    expected, SqlBeanUtil.getSqlValue(select(dbType), payload));
        }
    }

    // ==================== MySQL / MariaDB ====================

    /** MySQL 分支保持反斜杠规则，用 MySQL 词法解析必须能还原成原始值 */
    @Test
    public void mysqlDialects_roundTripUnderMySqlGrammar() {
        for (DbType dbType : new DbType[]{DbType.MySQL, DbType.MariaDB}) {
            for (String payload : PAYLOADS) {
                String literal = SqlBeanUtil.getSqlValue(select(dbType), payload);
                Lit lit = lexMySql(literal, 0);
                assertEquals(dbType + " 字面量提前闭合：" + literal, literal.length(), lit.end);
                assertEquals(dbType + " 字面量内容与输入不一致：" + literal, payload, lit.value);
            }
        }
    }

    /** 锁住历史形态：MySQL 的输出必须与 1.7.2 逐字节一致 */
    @Test
    public void mysqlDialects_outputIsByteIdenticalToLegacy() {
        for (String payload : PAYLOADS) {
            String legacy = "'" + legacyEscape(payload) + "'";
            String now = SqlBeanUtil.getSqlValue(select(DbType.MySQL), payload);
            assertEquals("MySQL 输出不应改变（payload=" + payload + "）", legacy, now);
        }
    }

    // ==================== LIKE 的 ESCAPE 语义 ====================

    /**
     * LIKE 模式串必须能在「字面量层 + LIKE 转义层」两层解析后还原成原始输入。
     * 这里直接解析 FlexSQL 生成的整条 SQL 里的模式串。
     */
    @Test
    public void likePattern_roundTripsThroughLiteralAndEscape() {
        for (DbType dbType : STANDARD_SQL) {
            for (String payload : new String[]{"50%_off", "C:\\temp\\a", "O'Reilly", "a\\%b", "100%"}) {
                String pattern = SqlBeanUtil.filterLikeWildcard(payload, dbType);
                String literal = "'" + pattern + "'";
                Lit lit = lexStandard(literal, 0);
                assertEquals(dbType + " LIKE 字面量提前闭合：" + literal, literal.length(), lit.end);
                assertEquals(dbType + " LIKE 模式还原失败：" + literal,
                        payload, likeUnescape(lit.value));
            }
        }
    }

    /** MySQL 的 LIKE 模式用 MySQL 词法 + LIKE 转义两层还原 */
    @Test
    public void likePattern_mysqlRoundTrips() {
        // 注意：不含反斜杠的值。反斜杠在 MySQL 的 LIKE 模式里另有一层转义问题，
        // 属于 1.7.2 就存在的历史行为，见 mysqlLikeBackslash_isUnchangedLegacyBehavior
        for (String payload : new String[]{"50%_off", "O'Reilly", "100%"}) {
            String pattern = SqlBeanUtil.filterLikeWildcard(payload, DbType.MySQL);
            String literal = "'" + pattern + "'";
            Lit lit = lexMySql(literal, 0);
            assertEquals("MySQL LIKE 字面量提前闭合：" + literal, literal.length(), lit.end);
            assertEquals("MySQL LIKE 模式还原失败：" + literal, payload, likeUnescape(lit.value));
        }
    }

    /**
     * 固定住 MySQL LIKE 里反斜杠的历史行为（1.7.2 与修复后完全一致）。
     *
     * <p>MySQL 分支本次未改动，因此 {@code C:\temp\a} 作为 LIKE 模式时，反斜杠会被当成
     * LIKE 转义前缀，实际匹配的是 {@code C:tempa}。这是 1.7.2 就有的缺陷，不属于本次
     * 注入修复范围（改它会让 MySQL 的 LIKE 输出发生变化）。</p>
     *
     * <p>这条用例的作用是：一旦有人修掉它，这里会变红，提醒同步更新结论而不是悄悄改变行为。</p>
     */
    @Test
    public void mysqlLikeBackslash_isUnchangedLegacyBehavior() {
        String pattern = SqlBeanUtil.filterLikeWildcard("C:\\temp\\a", DbType.MySQL);
        assertEquals("MySQL LIKE 反斜杠行为必须与 1.7.2 一致", "C:\\\\temp\\\\a", pattern);
        // 字面量解析后，反斜杠被 LIKE 当作转义前缀吃掉
        assertEquals("C:tempa", likeUnescape("C:\\temp\\a"));
    }

    /** 按 {@code ESCAPE '\'} 语义还原 LIKE 模式：\x → 字面 x */
    private static String likeUnescape(String pattern) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\' && i + 1 < pattern.length()) {
                out.append(pattern.charAt(++i));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
