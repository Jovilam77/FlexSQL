package cn.vonce.sql.model;

import cn.vonce.sql.annotation.SqlColumn;
import cn.vonce.sql.annotation.SqlId;
import cn.vonce.sql.annotation.SqlJSON;
import cn.vonce.sql.annotation.SqlTable;
import cn.vonce.sql.enumerate.IdType;

import java.util.Map;

/**
 * 带 @SqlJSON 字段的实体，用于验证方言 JSON 列类型映射与绑定参数转换（如 PostgreSQL JSON 列）。
 */
@SqlTable("T_JSON_META")
public class JsonMetaBean {

    @SqlId(type = IdType.AUTO)
    @SqlColumn("ID")
    private Integer id;

    @SqlColumn("NAME")
    private String name;

    @SqlJSON
    @SqlColumn("METADATA")
    private Map<String, Object> metadata;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata;
    }
}
