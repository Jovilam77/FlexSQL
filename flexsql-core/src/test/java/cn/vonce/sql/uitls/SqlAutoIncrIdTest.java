package cn.vonce.sql.uitls;

import cn.vonce.sql.annotation.SqlId;
import cn.vonce.sql.annotation.SqlTable;
import cn.vonce.sql.enumerate.IdType;
import org.junit.Assert;
import org.junit.Test;

/**
 * 回归测试：{@link SqlBeanUtil#isAutoIncrId(Class)} 只对 {@link IdType#AUTO} 返回 true。
 * <p>非自增主键（雪花 / UUID / ULID / NORMAL）由应用侧生成，插入时不应向 JDBC 请求 generatedKeys；
 * Oracle 驱动会返回 ROWID，强转 Number 会抛 ClassCastException（真库实测）。</p>
 */
public class SqlAutoIncrIdTest {

    @SqlTable("auto_user")
    static class AutoUser {
        @SqlId(type = IdType.AUTO)
        private Long id;
    }

    @SqlTable("snowflake_user")
    static class SnowflakeUser {
        @SqlId(type = IdType.SNOWFLAKE_ID_16)
        private Long id;
    }

    @SqlTable("uuid_user")
    static class UuidUser {
        @SqlId(type = IdType.UUID)
        private String id;
    }

    @SqlTable("normal_user")
    static class NormalUser {
        @SqlId(type = IdType.NORMAL)
        private Long id;
    }

    @Test
    public void isAutoIncrId_matchesIdType() {
        Assert.assertTrue("AUTO 需要回填生成主键", SqlBeanUtil.isAutoIncrId(AutoUser.class));
        Assert.assertFalse("雪花 id 不应请求 generatedKeys", SqlBeanUtil.isAutoIncrId(SnowflakeUser.class));
        Assert.assertFalse("UUID 不应请求 generatedKeys", SqlBeanUtil.isAutoIncrId(UuidUser.class));
        Assert.assertFalse("NORMAL 不应请求 generatedKeys", SqlBeanUtil.isAutoIncrId(NormalUser.class));
    }
}
