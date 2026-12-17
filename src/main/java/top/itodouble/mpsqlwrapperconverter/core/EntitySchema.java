package top.itodouble.mpsqlwrapperconverter.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** 实体 -> 表/列映射。列映射缺失时按驼峰转下划线推断。 */
public class EntitySchema {

    /** 实体简单类名，如 User */
    public final String entityName;
    /** 物理表名，如 sys_user */
    public String table;
    /** SQL 中使用的别名（可为空表示不设别名） */
    public String alias;
    /** 属性名 -> 列名 的显式映射（@TableField 等） */
    public final Map<String, String> columnMapping = new LinkedHashMap<>();
    /** 逻辑删除列，如 deleted；为 null 表示未启用 */
    public String logicDeleteColumn;
    /** 逻辑删除「未删除」取值，默认 0 */
    public String logicDeleteAliveValue = "0";
    /** 逻辑删除「已删除」取值，默认 1 */
    public String logicDeleteDeletedValue = "1";
    /** 主键属性名，默认 id */
    public String keyProperty = "id";

    public EntitySchema(String entityName) {
        this.entityName = entityName;
        this.table = Naming.camelToSnake(entityName);
    }

    public EntitySchema(String entityName, String table) {
        this.entityName = entityName;
        this.table = table == null || table.isEmpty() ? Naming.camelToSnake(entityName) : table;
    }

    public String column(String property) {
        if (property == null) {
            return null;
        }
        String mapped = columnMapping.get(property);
        if (mapped != null && !mapped.isEmpty()) {
            return mapped;
        }
        return Naming.camelToSnake(property);
    }

    public String qualifier() {
        if (alias != null && !alias.isEmpty()) {
            return alias;
        }
        if (table != null && !table.isEmpty()) {
            return table;
        }
        return entityName;
    }

    public String keyColumn() {
        return column(keyProperty);
    }

    public EntitySchema copy() {
        EntitySchema s = new EntitySchema(entityName, table);
        s.alias = alias;
        s.columnMapping.putAll(columnMapping);
        s.logicDeleteColumn = logicDeleteColumn;
        s.logicDeleteAliveValue = logicDeleteAliveValue;
        s.logicDeleteDeletedValue = logicDeleteDeletedValue;
        s.keyProperty = keyProperty;
        return s;
    }

    @Override
    public String toString() {
        return entityName + "(" + table + ")";
    }
}