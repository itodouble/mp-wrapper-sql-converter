package top.itodouble.mpsqlwrapperconverter.core;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 从 JSON 文件读取表结构，供命令行/测试使用。格式：
 * <pre>
 * {
 *   "defaults": { "tablePrefix": "sys_", "mapUnderscoreToCamelCase": true },
 *   "entities": {
 *     "User": {
 *       "table": "sys_user",
 *       "key": "id",
 *       "logicDelete": "deleted",
 *       "columns": { "name": "user_name", "deptId": "dept_id" }
 *     }
 *   }
 * }
 * </pre>
 */
public class JsonSchemaProvider implements SchemaProvider {

    private final Map<String, EntitySchema> entities = new LinkedHashMap<>();
    private final Map<String, Object> defaults = new LinkedHashMap<>();
    private String source = "json";

    public static JsonSchemaProvider load(Path file) throws IOException {
        Object root = Json.parse(file);
        JsonSchemaProvider p = new JsonSchemaProvider();
        p.source = file.getFileName().toString();
        p.read(root);
        return p;
    }

    public static JsonSchemaProvider ofJson(String json) {
        JsonSchemaProvider p = new JsonSchemaProvider();
        p.read(Json.parse(json));
        return p;
    }

    @SuppressWarnings("unchecked")
    private void read(Object root) {
        if (!(root instanceof Map)) {
            return;
        }
        Map<String, Object> map = (Map<String, Object>) root;
        Object d = map.get("defaults");
        if (d instanceof Map) {
            defaults.putAll((Map<String, Object>) d);
        }
        Object ents = map.get("entities");
        if (ents instanceof Map) {
            for (Map.Entry<String, Object> e : ((Map<String, Object>) ents).entrySet()) {
                if (!(e.getValue() instanceof Map)) {
                    continue;
                }
                Map<String, Object> def = (Map<String, Object>) e.getValue();
                String table = str(def.get("table"));
                EntitySchema schema = new EntitySchema(e.getKey(), table);
                String key = str(def.get("key"));
                if (key != null) {
                    schema.keyProperty = key;
                }
                schema.logicDeleteColumn = str(def.get("logicDelete"));
                String alive = str(def.get("logicDeleteAliveValue"));
                if (alive != null) {
                    schema.logicDeleteAliveValue = alive;
                }
                String deleted = str(def.get("logicDeleteDeletedValue"));
                if (deleted != null) {
                    schema.logicDeleteDeletedValue = deleted;
                }
                Object cols = def.get("columns");
                if (cols instanceof Map) {
                    for (Map.Entry<String, Object> c : ((Map<String, Object>) cols).entrySet()) {
                        String v = str(c.getValue());
                        if (v != null) {
                            schema.columnMapping.put(c.getKey(), v);
                        }
                    }
                }
                entities.put(e.getKey(), schema);
            }
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    @Override
    public EntitySchema resolve(String entitySimpleName) {
        if (entitySimpleName == null) {
            return null;
        }
        EntitySchema s = entities.get(entitySimpleName);
        if (s == null) {
            return null;
        }
        EntitySchema copy = s.copy();
        Object prefix = defaults.get("tablePrefix");
        boolean noTable = copy.table == null || copy.table.isEmpty();
        if (noTable) {
            copy.table = (prefix == null ? "" : String.valueOf(prefix)) + Naming.camelToSnake(copy.entityName);
        }
        return copy;
    }

    @Override
    public String describe() {
        return "JSON:" + source + "（" + entities.size() + " 个实体）";
    }
}