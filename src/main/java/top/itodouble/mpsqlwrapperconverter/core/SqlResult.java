package top.itodouble.mpsqlwrapperconverter.core;

import java.util.ArrayList;
import java.util.List;

/** 生成结果：内联版 + 参数化版 + 参数表 + 提示。 */
public class SqlResult {

    public String sql = "";
    public String parameterizedSql = "";
    public final List<String> params = new ArrayList<>();
    public final List<String> notes = new ArrayList<>();
    public String table;
    public String entity;
    public String kindLabel = "";

    public boolean hasParams() {
        return !params.isEmpty();
    }

    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("-- ").append(kindLabel);
        if (entity != null) {
            sb.append("  entity=").append(entity);
        }
        if (table != null) {
            sb.append("  table=").append(table);
        }
        sb.append('\n');
        sb.append(sql);
        if (hasParams()) {
            sb.append("\n\n-- 参数化版本\n").append(parameterizedSql);
            sb.append("\n-- 参数\n");
            for (int i = 0; i < params.size(); i++) {
                sb.append("--   ").append(i + 1).append(": ").append(params.get(i)).append('\n');
            }
        }
        if (!notes.isEmpty()) {
            sb.append('\n');
            for (String n : notes) {
                sb.append("-- 提示: ").append(n).append('\n');
            }
        }
        return sb.toString();
    }
}