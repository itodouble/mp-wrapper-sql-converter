package top.itodouble.mpsqlwrapperconverter.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 由 {@link Statement} 生成 SQL。同一个生成器可以用“内联字面量”和“参数化”两种模式各跑一遍。
 */
public class SqlGenerator {

    private static final Pattern NUMBER = Pattern.compile("[-+]?\\d+(\\.\\d+)?([lLfFdD])?");

    private final Statement st;
    private final SchemaProvider schemas;
    private final SqlOptions opt;
    private final Dialect dialect;
    private final boolean inline;

    private final List<String> params = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();

    private final Map<String, EntitySchema> cache = new LinkedHashMap<>();
    private final Map<String, Integer> aliasSeq = new LinkedHashMap<>();
    private final Map<String, String> joinAliases = new LinkedHashMap<>();

    private boolean joinMode;
    private EntitySchema main;

    private final List<String> selectParts = new ArrayList<>();
    private final List<Join> joins = new ArrayList<>();
    private final CondList where = new CondList();
    private final List<String> groupBy = new ArrayList<>();
    private final List<String> having = new ArrayList<>();
    private final List<String> orderBy = new ArrayList<>();
    private final List<String> lastParts = new ArrayList<>();
    private final List<String> sets = new ArrayList<>();

    private SqlGenerator(Statement st, SchemaProvider schemas, SqlOptions opt, boolean inline) {
        this.st = st;
        this.schemas = schemas;
        this.opt = opt;
        this.dialect = opt.dialect;
        this.inline = inline;
        this.whereRef = this.where;
    }

    public static SqlResult generate(Statement st, SchemaProvider schemas, SqlOptions opt) {
        if (schemas == null) {
            schemas = name -> null;
        }
        SqlGenerator inlineGen = new SqlGenerator(st, schemas, opt, true);
        String sql = inlineGen.build();

        SqlGenerator paramGen = new SqlGenerator(st, schemas, opt, false);
        String psql = paramGen.build();

        SqlResult r = new SqlResult();
        r.sql = sql;
        r.parameterizedSql = psql;
        r.params.addAll(paramGen.params);
        r.notes.addAll(inlineGen.notes);
        for (String n : st.notes) {
            if (!r.notes.contains(n)) {
                r.notes.add(n);
            }
        }
        r.entity = st.entity;
        r.table = inlineGen.main == null ? null : inlineGen.main.table;
        r.kindLabel = st.kind.label + (st.isMpj() ? "（MPJ 连表）" : "");
        return r;
    }

    // ------------------------------------------------------------------ 主流程

    private String build() {
        main = schemaOf(st.entity);
        detectJoinMode();
        preassignJoinAliases();
        collect();
        switch (st.kind) {
            case UPDATE:
                return buildUpdate();
            case DELETE:
                return buildDelete();
            case COUNT:
                return buildSelect(true);
            case PAGE:
                return buildSelect(false);
            case SELECT:
            default:
                return buildSelect(false);
        }
    }

    private void detectJoinMode() {
        if (st.isMpj()) {
            joinMode = true;
        }
        for (Call c : st.calls) {
            String n = c.name == null ? "" : c.name.toLowerCase();
            if (n.endsWith("join")) {
                joinMode = true;
            }
        }
        if (joinMode) {
            main.alias = opt.mainAlias;
        } else if (opt.aliasWhenSingleTable) {
            main.alias = opt.mainAlias;
        }
    }

    /** 先给所有 join 的实体定好别名，避免 select(...) 出现在 join 之前时拿不到别名。 */
    private void preassignJoinAliases() {
        for (Call c : st.calls) {
            if (c.name == null || !c.name.endsWith("Join") || c.args.isEmpty()) {
                continue;
            }
            String entity = ChainParser.classNameFromLiteral(c.args.get(0));
            if (entity == null) {
                continue;
            }
            String alias = c.args.size() > 1 && isStringLiteral(c.args.get(1))
                    ? stripOuterQuotes(c.args.get(1))
                    : autoAlias(entity);
            joinAliases.put(entity, alias);
            schemaOf(entity).alias = alias;
        }
    }

    private void collect() {
        for (Call c : st.calls) {
            if (c.name == null) {
                continue;
            }
            switch (c.name) {
                case "select":
                    for (String a : c.args) {
                        selectParts.add(col(a, st.entity));
                    }
                    break;
                case "selectAll":
                    if (c.args.isEmpty()) {
                        selectParts.add(qualifier(main) + "*");
                    } else {
                        for (String a : c.args) {
                            String ent = ChainParser.classNameFromLiteral(a);
                            selectParts.add(qualifier(schemaOf(ent)) + "*");
                        }
                    }
                    break;
                case "selectAs":
                    handleSelectAs(c);
                    break;
                case "leftJoin":
                case "rightJoin":
                case "innerJoin":
                case "join":
                case "fullJoin":
                    handleJoin(c);
                    break;
                case "on":
                    handleOn(c);
                    break;
                case "set":
                    addSet(c, false);
                    break;
                case "setSql":
                    addSet(c, true);
                    break;
                case "eq":
                case "ne":
                case "gt":
                case "ge":
                case "lt":
                case "le":
                    addCompare(c);
                    break;
                case "like":
                case "notLike":
                case "likeLeft":
                case "likeRight":
                    addLike(c);
                    break;
                case "between":
                case "notBetween":
                    addBetween(c);
                    break;
                case "in":
                case "notIn":
                    addIn(c);
                    break;
                case "isNull":
                case "isNotNull":
                    addNull(c);
                    break;
                case "exists":
                case "notExists":
                    addExists(c);
                    break;
                case "groupBy":
                    for (String a : c.args) {
                        groupBy.add(col(a, st.entity));
                    }
                    break;
                case "having":
                    addHaving(c);
                    break;
                case "orderByAsc":
                case "orderByDesc":
                    addOrder(c, "orderByDesc".equals(c.name));
                    break;
                case "orderBy":
                    addOrderByFull(c);
                    break;
                case "apply":
                    addApply(c);
                    break;
                case "last":
                    if (c.size() > 0) {
                        lastParts.add(stripOuterQuotes(c.arg(0)));
                    }
                    break;
                case "or":
                    if (c.args.isEmpty()) {
                        where.pending = "OR";
                    } else {
                        where.add("OR", "(" + nested(c.arg(0)) + ")");
                    }
                    break;
                case "and":
                    if (c.args.isEmpty()) {
                        where.pending = "AND";
                    } else {
                        where.add("AND", "(" + nested(c.arg(0)) + ")");
                    }
                    break;
                case "not":
                    where.add(where.pending, "NOT (" + nested(c.arg(0)) + ")");
                    where.pending = "AND";
                    break;
                case "nested":
                    where.add(where.pending, "(" + nested(c.arg(0)) + ")");
                    where.pending = "AND";
                    break;
                default:
                    if (c.name.endsWith("Join")) {
                        note("暂不支持的连表方法 " + c.name + "，已忽略");
                    } else if (c.name.startsWith("select") && !"selectPage".equals(c.name)) {
                        note("暂不支持的查询列方法 " + c.name + "，该列未出现在 SELECT 中");
                    }
                    break;
            }
        }
        if (selectParts.isEmpty()) {
            selectParts.add(joinMode ? qualifier(main) + "*" : "*");
        }
        if (st.idArg != null && !st.idArg.trim().isEmpty()) {
            String keyCol = qualifier(main) + quoteIfNeeded(main.keyColumn());
            List<String> items = enumerateCollection(st.idArg);
            if (items != null && !items.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (String item : items) {
                    if (sb.length() > 0) {
                        sb.append(", ");
                    }
                    sb.append(val(item));
                }
                where.add("AND", keyCol + " IN (" + sb + ")");
            } else {
                where.add("AND", keyCol + " = " + val(st.idArg));
            }
        }
        if (joinMode && st.kind == Statement.Kind.SELECT && !hasExplicitSelect()) {
            note("MPJ 连表未调用 select/selectAll，默认输出主表全部列（" + qualifier(main) + "*）");
        }
    }

    private boolean hasExplicitSelect() {
        for (Call c : st.calls) {
            if ("select".equals(c.name) || "selectAll".equals(c.name) || "selectAs".equals(c.name)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 片段

    private void handleSelectAs(Call c) {
        String alias = null;
        List<String> cols = new ArrayList<>();
        for (String a : c.args) {
            String t = a.trim();
            if ((t.startsWith("\"") && t.endsWith("\"")) || (t.startsWith("'") && t.endsWith("'"))) {
                alias = stripOuterQuotes(t);
            } else if (ChainParser.classNameFromLiteral(t) != null && cols.isEmpty() && c.args.size() > 2) {
                continue;
            } else {
                cols.add(t);
            }
        }
        if (cols.isEmpty()) {
            return;
        }
        for (int i = 0; i < cols.size(); i++) {
            String a = alias != null && i == cols.size() - 1 ? " AS " + quoteIfNeeded(alias) : "";
            selectParts.add(col(cols.get(i), st.entity) + a);
        }
    }

    private void handleJoin(Call c) {
        if (c.args.isEmpty()) {
            return;
        }
        String type = c.name.substring(0, c.name.length() - 4).toUpperCase();
        if (type.isEmpty()) {
            type = "INNER";
        }
        String first = c.args.get(0).trim();
        String entity = ChainParser.classNameFromLiteral(first);
        if (entity == null) {
            note("连表目标不是实体类字面量（" + first + "），该 JOIN 需手工补全");
            return;
        }
        Join j = new Join();
        j.type = type;
        j.entity = entity;
        EntitySchema js = schemaOf(entity);
        j.table = js.table;
        int idx = 1;
        if (c.args.size() > 1 && isStringLiteral(c.args.get(1))) {
            j.alias = stripOuterQuotes(c.args.get(1));
            idx = 2;
        } else {
            String assigned = joinAliases.get(entity);
            j.alias = assigned != null ? assigned : autoAlias(entity);
        }
        js.alias = j.alias;
        List<String> onArgs = c.args.subList(idx, c.args.size());
        for (int i = 0; i + 1 < onArgs.size(); i += 2) {
            j.conditions.add(col(onArgs.get(i), entity) + " = " + col(onArgs.get(i + 1), st.entity));
        }
        if (onArgs.size() % 2 == 1) {
            note("连表条件 " + c.name + " 的参数个数为奇数，最后一个已忽略");
        }
        joins.add(j);
    }

    private void handleOn(Call c) {
        if (joins.isEmpty()) {
            note("on(...) 之前没有 join，已忽略");
            return;
        }
        Join j = joins.get(joins.size() - 1);
        if (!c.args.isEmpty() && c.args.size() % 2 == 0) {
            for (int i = 0; i < c.args.size(); i += 2) {
                j.conditions.add(col(c.args.get(i), j.entity) + " = " + col(c.args.get(i + 1), st.entity));
            }
        } else if (!c.args.isEmpty()) {
            j.rawOn = stripOuterQuotes(c.args.get(0));
        }
    }

    private void addSet(Call c, boolean raw) {
        if (raw) {
            if (!c.args.isEmpty()) {
                sets.add(stripOuterQuotes(c.arg(0)));
            }
            return;
        }
        List<String> a = effectiveArgs(c, 2);
        if (a.size() < 2) {
            return;
        }
        sets.add(col(a.get(0), st.entity) + " = " + val(a.get(1)));
    }

    private void addCompare(Call c) {
        List<String> a = effectiveArgs(c, 2);
        if (a.size() < 2) {
            return;
        }
        String op = opOf(c.name);
        where.add(where.pending, col(a.get(0), st.entity) + " " + op + " " + val(a.get(1)));
        where.pending = "AND";
    }

    private void addLike(Call c) {
        List<String> a = effectiveArgs(c, 2);
        if (a.size() < 2) {
            return;
        }
        boolean not = "notLike".equals(c.name);
        String v = literalValue(a.get(1));
        String sqlVal;
        String pattern;
        if (v != null) {
            switch (c.name) {
                case "likeLeft":
                    pattern = "%" + v;
                    break;
                case "likeRight":
                    pattern = v + "%";
                    break;
                default:
                    pattern = "%" + v + "%";
                    break;
            }
            sqlVal = inline ? quoteString(pattern) : "?";
            if (!inline) {
                params.add("\"" + pattern + "\"");
            }
        } else {
            pattern = ("likeLeft".equals(c.name) ? "%" + a.get(1) : "likeRight".equals(c.name) ? a.get(1) + "%" : "%" + a.get(1) + "%");
            sqlVal = "?";
            params.add(pattern);
            note("like 的值来自变量（" + a.get(1) + "），已输出 ? 占位，参数按 " + pattern + " 处理");
        }
        where.add(where.pending, col(a.get(0), st.entity) + (not ? " NOT LIKE " : " LIKE ") + sqlVal);
        where.pending = "AND";
    }

    private void addBetween(Call c) {
        List<String> a = effectiveArgs(c, 3);
        if (a.size() < 3) {
            return;
        }
        String kw = "notBetween".equals(c.name) ? "NOT BETWEEN" : "BETWEEN";
        where.add(where.pending, col(a.get(0), st.entity) + " " + kw + " " + val(a.get(1)) + " AND " + val(a.get(2)));
        where.pending = "AND";
    }

    private void addIn(Call c) {
        List<String> a = effectiveArgs(c, 2);
        if (a.size() < 2) {
            return;
        }
        String kw = "notIn".equals(c.name) ? "NOT IN" : "IN";
        List<String> items = enumerateCollection(a.get(1));
        String colSql = col(a.get(0), st.entity);
        if (items != null && !items.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String item : items) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(val(item));
            }
            where.add(where.pending, colSql + " " + kw + " (" + sb + ")");
        } else if (items != null) {
            where.add(where.pending, "1 = 0");
            note("in 的集合为空，MyBatis-Plus 会生成 1 = 0");
        } else {
            String raw = a.get(1);
            if (!inline) {
                params.add(raw);
            }
            where.add(where.pending, colSql + " " + kw + " (?)");
            note("in 的集合不是字面量（" + raw + "），需要把集合元素展开后替换 ?");
        }
        where.pending = "AND";
    }

    private void addNull(Call c) {
        List<String> a = effectiveArgs(c, 1);
        if (a.isEmpty()) {
            return;
        }
        where.add(where.pending, col(a.get(0), st.entity) + ("isNull".equals(c.name) ? " IS NULL" : " IS NOT NULL"));
        where.pending = "AND";
    }

    private void addExists(Call c) {
        if (c.args.isEmpty()) {
            return;
        }
        String raw = stripOuterQuotes(c.arg(c.args.size() - 1));
        where.add(where.pending, ("notExists".equals(c.name) ? "NOT EXISTS (" : "EXISTS (") + raw + ")");
        where.pending = "AND";
    }

    private void addHaving(Call c) {
        if (c.args.isEmpty()) {
            return;
        }
        String raw = stripOuterQuotes(c.arg(0));
        List<String> values = c.args.subList(1, c.args.size());
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            char ch = raw.charAt(i);
            if (ch == '{' && i + 1 < raw.length() && Character.isDigit(raw.charAt(i + 1))) {
                int close = raw.indexOf('}', i);
                if (close < 0) {
                    sb.append(raw.substring(i));
                    break;
                }
                int idx = Integer.parseInt(raw.substring(i + 1, close));
                if (idx < values.size()) {
                    sb.append(val(values.get(idx)));
                } else {
                    sb.append('?');
                    note("having 的占位符 {" + idx + "} 没有对应参数");
                }
                i = close + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        having.add(sb.toString());
    }

    private void addOrder(Call c, boolean desc) {
        List<String> a = new ArrayList<>(c.args);
        if (a.size() >= 3 && isBooleanLiteral(a.get(0))) {
            // orderByAsc(condition, columns...)
            if ("false".equals(a.get(0).trim())) {
                return;
            }
            a.remove(0);
        }
        for (String s : a) {
            orderBy.add(col(s, st.entity) + (desc ? " DESC" : " ASC"));
        }
    }

    private void addOrderByFull(Call c) {
        List<String> a = new ArrayList<>(c.args);
        if (a.size() >= 3 && isBooleanLiteral(a.get(0))) {
            if ("false".equals(a.get(0).trim())) {
                return;
            }
            a.remove(0);
        }
        boolean desc = false;
        if (!a.isEmpty() && isBooleanLiteral(a.get(0))) {
            desc = "false".equals(a.get(0).trim());
            a.remove(0);
        }
        for (String s : a) {
            orderBy.add(col(s, st.entity) + (desc ? " DESC" : " ASC"));
        }
    }

    private void addApply(Call c) {
        if (c.args.isEmpty()) {
            return;
        }
        String raw = stripOuterQuotes(c.arg(0));
        List<String> values = c.args.subList(1, c.args.size());
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            char ch = raw.charAt(i);
            if (ch == '{' && i + 1 < raw.length() && Character.isDigit(raw.charAt(i + 1))) {
                int close = raw.indexOf('}', i);
                int idx = Integer.parseInt(raw.substring(i + 1, close));
                if (idx < values.size()) {
                    sb.append(val(values.get(idx)));
                } else {
                    sb.append("?");
                    note("apply 的占位符 {" + idx + "} 没有对应参数");
                }
                i = close + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        where.add(where.pending, "(" + sb + ")");
        where.pending = "AND";
    }

    private String nested(String lambda) {
        if (lambda == null || !lambda.contains("->")) {
            return lambda == null ? "" : stripOuterQuotes(lambda);
        }
        String body = lambda.substring(lambda.indexOf("->") + 2);
        List<Call> calls = ChainParser.parseChain(body);
        CondList sub = new CondList();
        for (Call c : calls) {
            handleNestedCall(sub, c);
        }
        return sub.renderInline();
    }

    private void handleNestedCall(CondList list, Call c) {
        CondList saved = whereRef;
        try {
            whereRef = list;
            collectOne(c);
        } finally {
            whereRef = saved;
        }
    }

    private CondList whereRef;

    private void collectOne(Call c) {
        // 简化：嵌套内部只处理最常见的条件方法
        switch (c.name) {
            case "eq":
            case "ne":
            case "gt":
            case "ge":
            case "lt":
            case "le":
                addCompareNested(c);
                break;
            case "like":
            case "notLike":
            case "likeLeft":
            case "likeRight":
                addLikeNested(c);
                break;
            case "in":
            case "notIn":
                addInNested(c);
                break;
            case "isNull":
            case "isNotNull":
                addNullNested(c);
                break;
            case "between":
            case "notBetween":
                addBetweenNested(c);
                break;
            case "or":
                if (c.args.isEmpty()) {
                    whereRef.pending = "OR";
                } else {
                    whereRef.add("OR", "(" + nested(c.arg(0)) + ")");
                }
                break;
            default:
                note("嵌套条件里暂不支持 " + c.name + "，已忽略");
                break;
        }
    }

    private void addCompareNested(Call c) {
        List<String> a = effectiveArgs(c, 2);
        if (a.size() < 2) {
            return;
        }
        whereRef.add(whereRef.pending, col(a.get(0), st.entity) + " " + opOf(c.name) + " " + val(a.get(1)));
        whereRef.pending = "AND";
    }

    private void addLikeNested(Call c) {
        List<String> a = effectiveArgs(c, 2);
        if (a.size() < 2) {
            return;
        }
        boolean not = "notLike".equals(c.name);
        String v = literalValue(a.get(1));
        String sqlVal;
        if (v != null) {
            String pattern = "likeLeft".equals(c.name) ? "%" + v : "likeRight".equals(c.name) ? v + "%" : "%" + v + "%";
            sqlVal = inline ? quoteString(pattern) : "?";
            if (!inline) {
                params.add("\"" + pattern + "\"");
            }
        } else {
            sqlVal = "?";
            params.add("%" + a.get(1) + "%");
        }
        whereRef.add(whereRef.pending, col(a.get(0), st.entity) + (not ? " NOT LIKE " : " LIKE ") + sqlVal);
        whereRef.pending = "AND";
    }

    private void addInNested(Call c) {
        List<String> a = effectiveArgs(c, 2);
        if (a.size() < 2) {
            return;
        }
        List<String> items = enumerateCollection(a.get(1));
        String kw = "notIn".equals(c.name) ? "NOT IN" : "IN";
        if (items != null) {
            StringBuilder sb = new StringBuilder();
            for (String item : items) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(val(item));
            }
            whereRef.add(whereRef.pending, col(a.get(0), st.entity) + " " + kw + " (" + sb + ")");
        } else {
            if (!inline) {
                params.add(a.get(1));
            }
            whereRef.add(whereRef.pending, col(a.get(0), st.entity) + " " + kw + " (?)");
        }
        whereRef.pending = "AND";
    }

    private void addNullNested(Call c) {
        List<String> a = effectiveArgs(c, 1);
        if (a.isEmpty()) {
            return;
        }
        whereRef.add(whereRef.pending, col(a.get(0), st.entity) + ("isNull".equals(c.name) ? " IS NULL" : " IS NOT NULL"));
        whereRef.pending = "AND";
    }

    private void addBetweenNested(Call c) {
        List<String> a = effectiveArgs(c, 3);
        if (a.size() < 3) {
            return;
        }
        whereRef.add(whereRef.pending, col(a.get(0), st.entity) + ("notBetween".equals(c.name) ? " NOT BETWEEN " : " BETWEEN ")
                + val(a.get(1)) + " AND " + val(a.get(2)));
        whereRef.pending = "AND";
    }

    // ------------------------------------------------------------------ 语句拼装

    private String buildSelect(boolean count) {
        StringBuilder sb = new StringBuilder();
        sb.append(kw("SELECT")).append(' ');
        sb.append(count ? "COUNT(*)" : String.join(",\n" + pad(7), selectParts));
        sb.append('\n').append(kw("FROM")).append(' ').append(tableRef(main));
        appendJoins(sb);
        appendWhere(sb);
        if (!count) {
            appendGroupHaving(sb);
            appendOrder(sb);
            appendPage(sb);
        }
        appendLast(sb);
        return sb.toString();
    }

    private String buildUpdate() {
        StringBuilder sb = new StringBuilder();
        sb.append(kw("UPDATE")).append(' ').append(tableRef(main));
        appendJoins(sb);
        sb.append('\n').append(kw("SET")).append(' ');
        if (sets.isEmpty()) {
            sb.append("-- 需要补全：update(T entity, wrapper) 的实体字段无法静态求值\n");
            sb.append(pad(4)).append("/* field = ? */");
            note("update(T entity, wrapper) 的 SET 来自实体对象，静态分析取不到，请手工补字段，或改用 UpdateWrapper.set(...)");
        } else {
            sb.append(String.join(",\n" + pad(4), sets));
        }
        appendWhere(sb);
        appendPage(sb);
        appendLast(sb);
        return sb.toString();
    }

    private String buildDelete() {
        StringBuilder sb = new StringBuilder();
        if (opt.appendLogicDelete && main.logicDeleteColumn != null) {
            // 开启 @TableLogic 时，MyBatis-Plus 的 delete 实际执行的是 UPDATE ... SET deleted = 1
            sb.append(kw("UPDATE")).append(' ').append(tableRef(main));
            appendJoins(sb);
            sb.append('\n').append(kw("SET")).append(' ')
                    .append(quoteIfNeeded(main.logicDeleteColumn)).append(" = ").append(main.logicDeleteDeletedValue);
            appendWhere(sb);
            appendPage(sb);
            appendLast(sb);
            note("检测到 @TableLogic：delete 实际执行逻辑删除，已生成 UPDATE ... SET "
                    + main.logicDeleteColumn + " = " + main.logicDeleteDeletedValue);
            return sb.toString();
        }
        sb.append(kw("DELETE")).append(' ').append(kw("FROM")).append(' ').append(tableRef(main));
        appendJoins(sb);
        appendWhere(sb);
        appendPage(sb);
        appendLast(sb);
        return sb.toString();
    }

    private void appendJoins(StringBuilder sb) {
        for (Join j : joins) {
            sb.append('\n').append(pad(2)).append(kw(j.type)).append(' ').append(kw("JOIN")).append(' ')
                    .append(quoteIfNeeded(j.table)).append(' ').append(quoteIfNeeded(j.alias));
            if (!j.conditions.isEmpty()) {
                sb.append('\n').append(pad(4)).append(kw("ON")).append(' ').append(String.join("\n" + pad(7) + "AND ", j.conditions));
            } else if (j.rawOn != null) {
                sb.append('\n').append(pad(4)).append(kw("ON")).append(' ').append(j.rawOn);
            } else {
                sb.append('\n').append(pad(4)).append(kw("ON")).append(" ?");
                note("JOIN " + j.entity + " 缺少连表条件，ON 需要补全");
            }
        }
    }

    private void appendWhere(StringBuilder sb) {
        appendLogicDelete();
        List<String> lines = where.render();
        if (lines.isEmpty()) {
            return;
        }
        sb.append('\n').append(kw("WHERE")).append(' ').append(lines.get(0));
        for (int i = 1; i < lines.size(); i++) {
            sb.append('\n').append(pad(2)).append(lines.get(i));
        }
    }

    private void appendLogicDelete() {
        if (!opt.appendLogicDelete || main.logicDeleteColumn == null) {
            return;
        }
        String colSql = qualifier(main) + quoteIfNeeded(main.logicDeleteColumn);
        where.add("AND", colSql + " = " + main.logicDeleteAliveValue);
    }

    private void appendGroupHaving(StringBuilder sb) {
        if (!groupBy.isEmpty()) {
            sb.append('\n').append(kw("GROUP BY")).append(' ').append(String.join(", ", groupBy));
        }
        if (!having.isEmpty()) {
            sb.append('\n').append(kw("HAVING")).append(' ').append(String.join(" AND ", having));
        }
    }

    private void appendOrder(StringBuilder sb) {
        if (!orderBy.isEmpty()) {
            sb.append('\n').append(kw("ORDER BY")).append(' ').append(String.join(", ", orderBy));
        }
    }

    private void appendPage(StringBuilder sb) {
        if (st.kind != Statement.Kind.PAGE) {
            return;
        }
        long num = st.pageNumber == null ? 1 : st.pageNumber;
        long size = st.pageSize == null ? 10 : st.pageSize;
        if (st.pageNumber == null) {
            note("分页参数未取到，已按 page=1,size=10 生成");
        }
        sb.append('\n').append(dialect.limit(num, size));
    }

    private void appendLast(StringBuilder sb) {
        for (String l : lastParts) {
            sb.append('\n').append(l);
        }
    }

    // ------------------------------------------------------------------ 表 / 列 / 值

    private EntitySchema schemaOf(String entity) {
        if (entity == null) {
            if (!cache.containsKey("?")) {
                EntitySchema s = new EntitySchema("Unknown", "?table");
                cache.put("?", s);
                note("实体未知，表名用 ?table 占位");
            }
            return cache.get("?");
        }
        EntitySchema s = cache.get(entity);
        if (s != null) {
            return s;
        }
        EntitySchema fromProvider = schemas.resolve(entity);
        s = fromProvider == null ? new EntitySchema(entity) : fromProvider;
        if (fromProvider == null) {
            note("表结构里没有 " + entity + "，按类名转下划线推断为 " + s.table);
        }
        cache.put(entity, s);
        return s;
    }

    private String autoAlias(String entity) {
        int seq = aliasSeq.merge(entity, 1, Integer::sum);
        String base = Naming.varStyle(entity);
        return seq == 1 ? base : base + seq;
    }

    private String qualifier(EntitySchema s) {
        if (s == null) {
            return "";
        }
        if (s.alias != null && !s.alias.isEmpty()) {
            return quoteIfNeeded(s.alias) + ".";
        }
        if (joinMode) {
            return quoteIfNeeded(s.table) + ".";
        }
        return "";
    }

    private String tableRef(EntitySchema s) {
        StringBuilder sb = new StringBuilder(quoteIfNeeded(s.table));
        if (s.alias != null && !s.alias.isEmpty() && !s.alias.equals(s.table)) {
            sb.append(' ').append(quoteIfNeeded(s.alias));
        }
        return sb.toString();
    }

    /** 解析列参数：lambda、字符串、Class。 */
    private String col(String rawArg, String defaultEntity) {
        if (rawArg == null) {
            return "?";
        }
        String a = rawArg.trim();
        if (a.isEmpty()) {
            return "?";
        }
        String cls = ChainParser.classFromLambda(a);
        if (cls != null) {
            String prop = ChainParser.propertyFromLambda(a);
            EntitySchema s = schemaOf(cls);
            return qualifier(s) + quoteIfNeeded(s.column(prop));
        }
        if (isStringLiteral(a)) {
            String content = stripOuterQuotes(a);
            return columnOfText(content, defaultEntity);
        }
        String classLiteral = ChainParser.classNameFromLiteral(a);
        if (classLiteral != null) {
            return qualifier(schemaOf(classLiteral)) + "*";
        }
        if (a.contains(".")) {
            String prefix = a.substring(0, a.indexOf('.'));
            String rest = a.substring(a.indexOf('.') + 1);
            return prefix + "." + (opt.mapStringColumns ? Naming.camelToSnake(rest) : rest);
        }
        EntitySchema s = schemaOf(defaultEntity);
        return qualifier(s) + quoteIfNeeded(s.column(a));
    }

    private String columnOfText(String content, String defaultEntity) {
        String text = content.trim();
        if (text.isEmpty()) {
            return "?";
        }
        int dot = text.indexOf('.');
        if (dot > 0) {
            String prefix = text.substring(0, dot);
            String rest = text.substring(dot + 1);
            if ("*".equals(rest)) {
                return prefix + ".*";
            }
            return prefix + "." + (opt.mapStringColumns ? Naming.camelToSnake(rest) : rest);
        }
        if ("*".equals(text)) {
            return joinMode ? qualifier(schemaOf(defaultEntity)) + "*" : "*";
        }
        String column = opt.mapStringColumns ? Naming.camelToSnake(text) : text;
        if (joinMode) {
            return qualifier(schemaOf(defaultEntity)) + quoteIfNeeded(column);
        }
        return quoteIfNeeded(column);
    }

    private String val(String rawArg) {
        String raw = rawArg == null ? "" : rawArg.trim();
        String literal = literalValue(raw);
        if (literal != null) {
            if (inline) {
                return quoteString(literal);
            }
            params.add("\"" + literal + "\"");
            return "?";
        }
        if (isNumber(raw)) {
            String num = raw.replaceAll("[lLfFdD]$", "");
            if (inline) {
                return num;
            }
            params.add(num);
            return "?";
        }
        String b = booleanLiteral(raw);
        if (b != null) {
            if (inline) {
                return b;
            }
            params.add(raw);
            return "?";
        }
        if ("null".equals(raw)) {
            return "NULL";
        }
        if (isCharLiteral(raw)) {
            if (inline) {
                return quoteString(raw.substring(1, 2));
            }
            params.add(raw);
            return "?";
        }
        if (!inline) {
            params.add(raw);
        }
        note("值 " + raw + " 不是字面量，输出为 ? 占位（参数见参数表）");
        return "?";
    }

    private String booleanLiteral(String raw) {
        if ("true".equals(raw) || "Boolean.TRUE".equals(raw)) {
            return dialect.trueLiteral;
        }
        if ("false".equals(raw) || "Boolean.FALSE".equals(raw)) {
            return dialect.falseLiteral;
        }
        return null;
    }

    private String literalValue(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.length() >= 6 && s.startsWith("\"\"\"") && s.endsWith("\"\"\"")) {
            return unescape(s.substring(3, s.length() - 3));
        }
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return unescape(s.substring(1, s.length() - 1));
        }
        return null;
    }

    private String unescape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char e = s.charAt(++i);
                switch (e) {
                    case 'n':
                        sb.append('\n');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    default:
                        sb.append(e);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private String quoteString(String value) {
        String escaped = value.replace("'", "''");
        if (dialect == Dialect.MYSQL) {
            escaped = escaped.replace("\\", "\\\\");
        }
        return "'" + escaped + "'";
    }

    private String quoteIfNeeded(String ident) {
        if (ident == null || ident.isEmpty()) {
            return ident;
        }
        if (!opt.quoteIdentifiers) {
            return ident;
        }
        if (!ChainParser.isPlainIdentifier(ident)) {
            return ident;
        }
        return dialect.quote(ident);
    }

    private String kw(String word) {
        return opt.uppercaseKeywords ? word : word.toLowerCase();
    }

    private String pad(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(' ');
        }
        return sb.toString();
    }

    private String opOf(String name) {
        switch (name) {
            case "ne":
                return "<>";
            case "gt":
                return ">";
            case "ge":
                return ">=";
            case "lt":
                return "<";
            case "le":
                return "<=";
            default:
                return "=";
        }
    }

    /** 去掉 MyBatis-Plus 条件重载里的第一个 boolean 参数。 */
    private List<String> effectiveArgs(Call c, int expected) {
        List<String> a = new ArrayList<>(c.args);
        if (a.size() == expected + 1 && isConditionArg(a.get(0))) {
            String cond = a.get(0).trim();
            a.remove(0);
            if ("false".equals(cond)) {
                return new ArrayList<>();
            }
        }
        return a;
    }

    private boolean isConditionArg(String s) {
        String t = s.trim();
        return "true".equals(t) || "false".equals(t) || "Boolean.TRUE".equals(t) || "Boolean.FALSE".equals(t)
                || t.endsWith("()") || t.contains("!=") || t.startsWith("!");
    }

    private boolean isBooleanLiteral(String s) {
        String t = s.trim();
        return "true".equals(t) || "false".equals(t);
    }

    private boolean isNumber(String s) {
        return NUMBER.matcher(s).matches();
    }

    private boolean isCharLiteral(String s) {
        return s.length() == 3 && s.charAt(0) == '\'' && s.charAt(2) == '\'';
    }

    private boolean isStringLiteral(String s) {
        String t = s.trim();
        return t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"");
    }

    private String stripOuterQuotes(String s) {
        String v = literalValue(s);
        return v != null ? v : s;
    }

    /** 枚举 / 常量集合的字面量展开：Arrays.asList(1,2)、List.of(1,2)、new Long[]{1,2}。 */
    private List<String> enumerateCollection(String arg) {
        if (arg == null) {
            return null;
        }
        String a = arg.trim();
        int open = -1;
        int close = -1;
        int idx = a.indexOf("Arrays.asList(");
        if (idx >= 0) {
            open = idx + "Arrays.asList".length();
        } else if ((idx = a.indexOf("List.of(")) >= 0) {
            open = idx + "List.of".length();
        } else if ((idx = a.indexOf("Collections.singletonList(")) >= 0) {
            open = idx + "Collections.singletonList".length();
        } else if (a.startsWith("new ") && a.contains("{") && a.indexOf('{') < a.lastIndexOf('}')) {
            open = a.indexOf('{');
            close = a.lastIndexOf('}');
        }
        if (open < 0) {
            return null;
        }
        if (close < 0) {
            close = ChainParser.matchParen(a, open);
        }
        if (close <= open) {
            return null;
        }
        String inner = a.substring(open + 1, close);
        if (inner.trim().isEmpty()) {
            return new ArrayList<>();
        }
        return ChainParser.splitTopLevel(inner);
    }

    private void note(String msg) {
        if (msg != null && !notes.contains(msg)) {
            notes.add(msg);
        }
    }

    // ------------------------------------------------------------------ 结构体

    private static final class Join {
        String type = "LEFT";
        String entity;
        String table;
        String alias;
        final List<String> conditions = new ArrayList<>();
        String rawOn;
    }

    private static final class CondList {
        final List<String> connectors = new ArrayList<>();
        final List<String> sqls = new ArrayList<>();
        String pending = "AND";

        void add(String connector, String sql) {
            if (sql == null || sql.trim().isEmpty()) {
                return;
            }
            connectors.add(connector == null ? "AND" : connector);
            sqls.add(sql);
        }

        List<String> render() {
            List<String> lines = new ArrayList<>();
            for (int i = 0; i < sqls.size(); i++) {
                lines.add(i == 0 ? sqls.get(i) : connectors.get(i) + " " + sqls.get(i));
            }
            return lines;
        }

        String renderInline() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < sqls.size(); i++) {
                if (i > 0) {
                    sb.append(' ').append(connectors.get(i)).append(' ');
                }
                sb.append(sqls.get(i));
            }
            return sb.toString();
        }
    }
}