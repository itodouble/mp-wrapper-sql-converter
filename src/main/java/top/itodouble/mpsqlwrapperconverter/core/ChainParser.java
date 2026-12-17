package top.itodouble.mpsqlwrapperconverter.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 把一段 MyBatis-Plus / MyBatis-Plus-Join 代码解析成 {@link Statement}。
 *
 * <p>支持两种常见写法：</p>
 * <pre>
 * userMapper.selectList(new LambdaQueryWrapper&lt;User&gt;().eq(User::getName, "a"));
 *
 * LambdaQueryWrapper&lt;User&gt; w = new LambdaQueryWrapper&lt;&gt;();
 * w.eq(User::getName, "a");
 * w.orderByDesc(User::getId);
 * userMapper.selectList(w);
 * </pre>
 */
public final class ChainParser {

    private static final Set<String> TERMINALS = new HashSet<>(Arrays.asList(
            "selectList", "selectOne", "selectMaps", "selectObjs",
            "selectCount", "selectPage", "selectMapsPage",
            "update", "delete", "selectById", "deleteById", "selectBatchIds"
    ));

    private static final Set<String> WRAPPER_SUFFIX = new HashSet<>(Arrays.asList(
            "LambdaQueryWrapper", "QueryWrapper", "LambdaUpdateWrapper", "UpdateWrapper",
            "LambdaQueryChainWrapper", "QueryChainWrapper", "UpdateChainWrapper", "LambdaUpdateChainWrapper",
            "MPJLambdaWrapper", "MPJQueryWrapper", "MPJUpdateWrapper", "MPJLambdaUpdateWrapper"
    ));

    private static final Set<String> FACTORY_METHODS = new HashSet<>(Arrays.asList(
            "lambdaQuery", "query", "lambdaUpdate", "update"
    ));

    private ChainParser() {
    }

    /** 解析入口。 */
    public static Statement parse(String code) {
        Statement st = new Statement();
        if (code == null) {
            return st;
        }
        String src = code.trim();
        if (src.isEmpty()) {
            return st;
        }

        Terminal term = findLastTerminal(src);
        String wrapperScope = src;

        if (term != null) {
            st.kind = term.kind;
            st.mapper = term.receiver;
            String argsText = join(term.args);
            int newIdx = indexOfWrapperConstruction(argsText);
            if (newIdx >= 0) {
                wrapperScope = argsText;
            }
            parsePage(term, st);
            parseIdArg(term, st);
        }

        WrapperDef def = findWrapper(wrapperScope, term);
        if (def == null) {
            def = new WrapperDef();
            st.note("没有识别到 Wrapper 构造（new XxxWrapper / Wrappers.lambdaQuery），已按空条件生成");
        }
        st.wrapperType = def.type;
        st.mpj = def.isMpj();
        st.calls.addAll(def.calls);

        st.entity = firstNonEmpty(def.entity, entityFromMapper(st.mapper), entityFromCalls(def.calls));
        if (st.entity == null) {
            st.note("无法推断实体类，表名/列名使用占位符，请在设置里补充映射或选中包含 new XxxWrapper<Entity>() 的代码");
        }
        if (st.kind == Statement.Kind.SELECT && st.mapper == null) {
            st.note("未找到 selectList/selectPage 等结束调用，按 SELECT 生成");
        }
        if (st.kind == Statement.Kind.UPDATE && def.type != null && !def.type.toLowerCase().contains("update")) {
            st.note("update 一般搭配 UpdateWrapper / LambdaUpdateWrapper，当前为 " + def.type);
        }
        if (def.entity == null && st.entity != null && st.mpj) {
            st.note("MPJ 建议显式写 new MPJLambdaWrapper<" + st.entity + ">()，否则主表可能推断错误");
        }
        return st;
    }

    // ------------------------------------------------------------------ 终端调用

    private static final class Terminal {
        Statement.Kind kind;
        String receiver;
        String method;
        List<String> args = new ArrayList<>();
        int pos;
    }

    private static Terminal findLastTerminal(String s) {
        Terminal found = null;
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipString(s, i);
                continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                i = skipLineComment(s, i);
                continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                i = skipBlockComment(s, i);
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                int idStart = i;
                String ident = readIdent(s, i);
                int p = i + ident.length();
                int q = skipWs(s, p);
                if (q < n && s.charAt(q) == '.') {
                    int r = skipWs(s, q + 1);
                    if (r < n && Character.isJavaIdentifierStart(s.charAt(r))) {
                        String method = readIdent(s, r);
                        int afterMethod = skipWs(s, r + method.length());
                        if (afterMethod < n && s.charAt(afterMethod) == '(' && TERMINALS.contains(method)) {
                            int end = matchParen(s, afterMethod);
                            String inner = s.substring(afterMethod + 1, Math.max(afterMethod + 1, end));
                            Terminal t = new Terminal();
                            t.kind = kindOf(method);
                            t.receiver = ident;
                            t.method = method;
                            t.args = splitTopLevel(inner);
                            t.pos = idStart;
                            found = t;
                            i = end + 1;
                            continue;
                        }
                        i = r + method.length();
                        continue;
                    }
                }
                i = p;
                continue;
            }
            i++;
        }
        return found;
    }

    private static Statement.Kind kindOf(String method) {
        switch (method) {
            case "selectCount":
                return Statement.Kind.COUNT;
            case "selectPage":
            case "selectMapsPage":
                return Statement.Kind.PAGE;
            case "update":
                return Statement.Kind.UPDATE;
            case "delete":
            case "deleteById":
                return Statement.Kind.DELETE;
            default:
                return Statement.Kind.SELECT;
        }
    }

    private static void parsePage(Terminal term, Statement st) {
        if (term.kind != Statement.Kind.PAGE || term.args.isEmpty()) {
            return;
        }
        String first = term.args.get(0);
        int page = indexOf("new Page", first);
        String expr = first;
        if (page >= 0) {
            String text = first.substring(page);
            int open = text.indexOf('(');
            int close = text.lastIndexOf(')');
            if (open >= 0 && close > open) {
                expr = text.substring(open + 1, close);
            }
        }
        List<String> parts = splitTopLevel(expr);
        if (parts.size() >= 2) {
            Long num = asLong(parts.get(0));
            Long size = asLong(parts.get(1));
            if (num != null && size != null) {
                st.pageNumber = num;
                st.pageSize = size;
            } else {
                st.note("分页参数不是字面量（" + parts.get(0) + "," + parts.get(1) + "），分页子句改用占位值");
            }
        }
    }

    private static void parseIdArg(Terminal term, Statement st) {
        if ("selectById".equals(term.method) || "deleteById".equals(term.method)) {
            if (!term.args.isEmpty()) {
                st.idArg = term.args.get(0);
            }
        }
        if ("selectBatchIds".equals(term.method) && term.args.size() >= 1) {
            st.idArg = term.args.get(term.args.size() - 1);
            st.note("selectBatchIds 按 IN 主键生成");
        }
    }

    // ------------------------------------------------------------------ Wrapper

    static final class WrapperDef {
        String type;
        String entity;
        String varName;
        boolean mpj;
        final List<Call> calls = new ArrayList<>();
        final List<Integer> positions = new ArrayList<>();

        boolean isMpj() {
            return mpj || (type != null && type.startsWith("MPJ"));
        }
    }

    private static WrapperDef findWrapper(String scope, Terminal term) {
        WrapperDef def = null;
        int ctor = indexOfWrapperConstruction(scope);
        if (ctor >= 0) {
            def = parseConstruction(scope, ctor);
            // 变量式：LamdbaQueryWrapper<User> w = new ...; 之后的 w.eq(...) 也算进来
            if (def.varName != null) {
                collectVarCalls(scope, def);
            }
        } else if (term != null) {
            for (String arg : term.args) {
                String name = arg.trim();
                if (!isPlainIdentifier(name) || "null".equals(name)) {
                    continue;
                }
                WrapperDef candidate = new WrapperDef();
                candidate.varName = name;
                collectVarCalls(scope, candidate);
                if (candidate.type == null) {
                    candidate.entity = genericFromDeclaration(scope, name);
                }
                if (!candidate.calls.isEmpty() || candidate.type != null) {
                    def = candidate;
                    break;
                }
            }
        }
        if (def == null) {
            return null;
        }
        if (def.type == null) {
            def.type = "QueryWrapper";
        }
        def.mpj = def.isMpj();
        return def;
    }

    private static WrapperDef parseConstruction(String s, int ctorPos) {
        WrapperDef def = new WrapperDef();
        int n = s.length();
        int p = ctorPos;

        // 构造函数形式：new XxxWrapper<T>(...)
        String afterNew = readIdent(s, skipWs(s, p + 3));
        int typeEnd = skipWs(s, p + 3) + afterNew.length();
        String generic = null;
        int q = skipWs(s, typeEnd);
        if (q < n && s.charAt(q) == '<') {
            int close = matchAngle(s, q);
            if (close > q) {
                generic = s.substring(q + 1, close);
                q = skipWs(s, close + 1);
            }
        }
        if (q < n && s.charAt(q) == '(') {
            int end = matchParen(s, q);
            def.type = simpleName(afterNew);
            def.entity = firstTypeArg(generic);
            def.mpj = def.type.startsWith("MPJ");
            if (def.entity == null) {
                List<String> ctorArgs = splitTopLevel(s.substring(q + 1, Math.max(q + 1, end)));
                for (String a : ctorArgs) {
                    String cls = classNameFromLiteral(a.trim());
                    if (cls != null) {
                        def.entity = cls;
                        break;
                    }
                }
            }
            int cursor = end + 1;
            def.varName = declarationNameBefore(s, ctorPos);
            if (def.varName != null && def.entity == null) {
                String declGeneric = genericFromDeclaration(s, def.varName);
                if (declGeneric != null) {
                    def.entity = firstTypeArg(declGeneric);
                }
            }
            chainFrom(s, cursor, def);
            return def;
        }

        // 工厂形式：Wrappers.<User>lambdaQuery() / Wrappers.lambdaQuery(User.class)
        def.type = "LambdaQueryWrapper";
        int dot = s.indexOf('.', p + "Wrappers".length() - 1);
        if (dot > 0) {
            int r = skipWs(s, dot + 1);
            if (r < n && s.charAt(r) == '<') {
                int close = matchAngle(s, r);
                if (close > r) {
                    def.entity = firstTypeArg(s.substring(r + 1, close));
                    r = skipWs(s, close + 1);
                }
            }
            String factory = readIdent(s, r);
            int open = skipWs(s, r + factory.length());
            if (FACTORY_METHODS.contains(factory) && open < n && s.charAt(open) == '(') {
                int end = matchParen(s, open);
                List<String> args = splitTopLevel(s.substring(open + 1, Math.max(open + 1, end)));
                if (def.entity == null) {
                    for (String a : args) {
                        String cls = classNameFromLiteral(a.trim());
                        if (cls != null) {
                            def.entity = cls;
                            break;
                        }
                    }
                }
                if (factory.toLowerCase().contains("update")) {
                    def.type = "LambdaUpdateWrapper";
                }
                def.varName = declarationNameBefore(s, p);
                chainFrom(s, end + 1, def);
                return def;
            }
        }
        return def;
    }

    private static void collectVarCalls(String s, WrapperDef def) {
        String var = def.varName;
        if (var == null) {
            return;
        }
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipString(s, i);
                continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                i = skipLineComment(s, i);
                continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                i = skipBlockComment(s, i);
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                String ident = readIdent(s, i);
                int p = i + ident.length();
                int q = skipWs(s, p);
                if (ident.equals(var) && q < n && s.charAt(q) == '.') {
                    int r = skipWs(s, q + 1);
                    if (r < n && Character.isJavaIdentifierStart(s.charAt(r))) {
                        String method = readIdent(s, r);
                        int open = skipWs(s, r + method.length());
                        if (open < n && s.charAt(open) == '(') {
                            int end = matchParen(s, open);
                            def.calls.add(new Call(method, splitTopLevel(s.substring(open + 1, Math.max(open + 1, end)))));
                            def.positions.add(i);
                            // 同一个语句里的后续链式调用：wrapper.eq(..).like(..)
                            i = chainFrom(s, end + 1, def);
                            continue;
                        }
                    }
                }
                i = p;
                continue;
            }
            i++;
        }
    }

    private static int chainFrom(String s, int cursor, WrapperDef def) {
        int n = s.length();
        int p = cursor;
        while (p < n) {
            int q = skipWs(s, p);
            if (q >= n || s.charAt(q) != '.') {
                return p;
            }
            int r = skipWs(s, q + 1);
            if (r >= n || !Character.isJavaIdentifierStart(s.charAt(r))) {
                return p;
            }
            String method = readIdent(s, r);
            int open = skipWs(s, r + method.length());
            if (open >= n || s.charAt(open) != '(') {
                return p;
            }
            int end = matchParen(s, open);
            def.calls.add(new Call(method, splitTopLevel(s.substring(open + 1, Math.max(open + 1, end)))));
            def.positions.add(r);
            p = end + 1;
        }
        return p;
    }

    /** 找到 new XxxWrapper / Wrappers.lambdaQuery 的起点；优先最后一个 MPJ/普通构造。 */
    private static int indexOfWrapperConstruction(String s) {
        int found = -1;
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipString(s, i);
                continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                i = skipLineComment(s, i);
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                String ident = readIdent(s, i);
                if ("new".equals(ident)) {
                    int q = skipWs(s, i + 3);
                    if (q < n && Character.isJavaIdentifierStart(s.charAt(q))) {
                        String type = readIdent(s, q);
                        String simple = simpleName(type);
                        if (WRAPPER_SUFFIX.contains(simple) || simple.endsWith("Wrapper")) {
                            found = i;
                        }
                    }
                } else if ("Wrappers".equals(ident)) {
                    int q = skipWs(s, i + ident.length());
                    if (q < n && s.charAt(q) == '.') {
                        found = i;
                    }
                }
                i += ident.length();
                continue;
            }
            i++;
        }
        return found;
    }

    private static String declarationNameBefore(String s, int pos) {
        int p = pos - 1;
        while (p >= 0 && Character.isWhitespace(s.charAt(p))) {
            p--;
        }
        if (p < 0 || s.charAt(p) != '=') {
            return null;
        }
        p--;
        while (p >= 0 && Character.isWhitespace(s.charAt(p))) {
            p--;
        }
        int end = p + 1;
        while (p >= 0 && Character.isJavaIdentifierPart(s.charAt(p))) {
            p--;
        }
        String name = s.substring(p + 1, end);
        return name.isEmpty() ? null : name;
    }

    private static String genericFromDeclaration(String s, String varName) {
        int from = 0;
        while (from < s.length()) {
            int idx = s.indexOf(varName, from);
            if (idx < 0) {
                return null;
            }
            from = idx + varName.length();
            int p = idx - 1;
            while (p >= 0 && Character.isWhitespace(s.charAt(p))) {
                p--;
            }
            if (p < 0 || s.charAt(p) != '>') {
                continue;
            }
            int depth = 0;
            int q = p;
            boolean broken = false;
            while (q >= 0) {
                char c = s.charAt(q);
                if (c == '>') {
                    depth++;
                } else if (c == '<') {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                } else if (c == ';' || c == '{' || c == '(' || c == ')') {
                    broken = true;
                    break;
                }
                q--;
            }
            if (broken || q < 0) {
                continue;
            }
            String gen = s.substring(q + 1, p);
            if (gen.contains("=") || gen.length() > 120) {
                continue;
            }
            return gen;
        }
        return null;
    }

    private static String entityFromMapper(String mapper) {
        if (mapper == null) {
            return null;
        }
        return Naming.mapperToEntity(mapper);
    }

    private static String entityFromCalls(List<Call> calls) {
        for (Call c : calls) {
            for (String a : c.args) {
                int idx = a.indexOf("::");
                if (idx > 0) {
                    String left = a.substring(0, idx).trim();
                    left = left.substring(left.lastIndexOf('.') + 1);
                    if (isPlainIdentifier(left) && Character.isUpperCase(left.charAt(0))) {
                        return left;
                    }
                }
                int cl = indexOf(".class", a.trim());
                if (cl > 0) {
                    String cls = classNameFromLiteral(a.trim());
                    if (cls != null) {
                        return cls;
                    }
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ 字符工具

    static int skipWs(String s, int p) {
        int n = s.length();
        while (p < n) {
            char c = s.charAt(p);
            if (Character.isWhitespace(c) || c == '\uFEFF') {
                p++;
            } else if (c == '/' && p + 1 < n && s.charAt(p + 1) == '/') {
                p = skipLineComment(s, p);
            } else if (c == '/' && p + 1 < n && s.charAt(p + 1) == '*') {
                p = skipBlockComment(s, p);
            } else {
                break;
            }
        }
        return p;
    }

    static int skipString(String s, int p) {
        char quote = s.charAt(p);
        if (quote == '"' && p + 2 < s.length() && s.charAt(p + 1) == '"' && s.charAt(p + 2) == '"') {
            int idx = s.indexOf("\"\"\"", p + 3);
            return idx < 0 ? s.length() : idx + 3;
        }
        int i = p + 1;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == quote) {
                return i + 1;
            }
            i++;
        }
        return s.length();
    }

    static int skipLineComment(String s, int p) {
        int i = p;
        while (i < s.length() && s.charAt(i) != '\n') {
            i++;
        }
        return i;
    }

    static int skipBlockComment(String s, int p) {
        int idx = s.indexOf("*/", p + 2);
        return idx < 0 ? s.length() : idx + 2;
    }

    static String readIdent(String s, int p) {
        int i = p;
        while (i < s.length() && Character.isJavaIdentifierPart(s.charAt(i))) {
            i++;
        }
        return s.substring(p, i);
    }

    /** 返回与 openPos 处括号匹配的右括号下标；未闭合返回末尾。 */
    static int matchParen(String s, int openPos) {
        int depth = 0;
        int i = openPos;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipString(s, i);
                continue;
            }
            if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/') {
                i = skipLineComment(s, i);
                continue;
            }
            if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
                i = skipBlockComment(s, i);
                continue;
            }
            if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
            i++;
        }
        return Math.max(openPos, s.length() - 1);
    }

    static int matchAngle(String s, int openPos) {
        int depth = 0;
        int i = openPos;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipString(s, i);
                continue;
            }
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            } else if (c == ';' || c == '{' || c == '}') {
                return -1;
            }
            i++;
        }
        return -1;
    }

    /** 顶层逗号切分，忽略括号/泛型/字符串内部。 */
    static List<String> splitTopLevel(String s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.trim().isEmpty()) {
            return out;
        }
        int depth = 0;
        int angle = 0;
        int start = 0;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipString(s, i);
                continue;
            }
            if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            } else if (c == '<' && i > 0 && isGenericOpen(s, i)) {
                angle++;
            } else if (c == '>' && angle > 0) {
                angle--;
            } else if (c == ',' && depth == 0 && angle == 0) {
                out.add(s.substring(start, i).trim());
                start = i + 1;
            }
            i++;
        }
        String last = s.substring(start).trim();
        if (!last.isEmpty()) {
            out.add(last);
        }
        return out;
    }

    private static boolean isGenericOpen(String s, int i) {
        int p = i - 1;
        while (p >= 0 && Character.isWhitespace(s.charAt(p))) {
            p--;
        }
        if (p < 0) {
            return false;
        }
        char prev = s.charAt(p);
        return Character.isJavaIdentifierPart(prev) || prev == '.' || prev == '>' || prev == '?';
    }

    static boolean isPlainIdentifier(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        if (!Character.isJavaIdentifierStart(s.charAt(0))) {
            return false;
        }
        for (int i = 1; i < s.length(); i++) {
            if (!Character.isJavaIdentifierPart(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static String simpleName(String type) {
        if (type == null) {
            return null;
        }
        String t = type.trim();
        int lt = t.indexOf('<');
        if (lt > 0) {
            t = t.substring(0, lt);
        }
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    static String firstTypeArg(String generic) {
        if (generic == null || generic.trim().isEmpty()) {
            return null;
        }
        List<String> parts = splitTopLevel(generic);
        if (parts.isEmpty()) {
            return null;
        }
        String first = parts.get(0).trim();
        if (first.endsWith(".class")) {
            first = first.substring(0, first.length() - ".class".length());
        }
        first = simpleName(first);
        if (first.isEmpty() || "?".equals(first) || first.contains("?")) {
            return null;
        }
        return first;
    }

    static String classNameFromLiteral(String arg) {
        String a = arg.trim();
        if (!a.endsWith(".class")) {
            return null;
        }
        String cls = a.substring(0, a.length() - ".class".length()).trim();
        cls = simpleName(cls);
        if (cls.isEmpty() || !Character.isUpperCase(cls.charAt(0))) {
            return null;
        }
        return cls;
    }

    static int indexOf(String needle, String haystack) {
        return haystack == null ? -1 : haystack.indexOf(needle);
    }

    private static String join(List<String> args) {
        return String.join(", ", args);
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    private static Long asLong(String s) {
        try {
            return Long.parseLong(s.trim().replace("L", "").replace("l", ""));
        } catch (RuntimeException e) {
            return null;
        }
    }

    static List<String> emptyArgs() {
        return Collections.emptyList();
    }

    /** 解析 `w -> w.eq(..).like(..)` 或 `w.eq(..)` 这类片段的方法链。 */
    public static List<Call> parseChain(String text) {
        WrapperDef def = new WrapperDef();
        if (text == null) {
            return def.calls;
        }
        int i = 0;
        while (i < text.length() && !Character.isJavaIdentifierStart(text.charAt(i))) {
            i++;
        }
        if (i >= text.length()) {
            return def.calls;
        }
        String ident = readIdent(text, i);
        chainFrom(text, i + ident.length(), def);
        return def.calls;
    }

    /** 从 `User::getName` / `getName` 推断属性名。 */
    public static String propertyFromLambda(String arg) {
        if (arg == null) {
            return null;
        }
        String a = arg.trim();
        int idx = a.indexOf("::");
        String method = idx >= 0 ? a.substring(idx + 2).trim() : a;
        if (method.startsWith("get") && method.length() > 3 && Character.isUpperCase(method.charAt(3))) {
            method = method.substring(3);
        } else if (method.startsWith("is") && method.length() > 2 && Character.isUpperCase(method.charAt(2))) {
            method = method.substring(2);
        }
        return Naming.decapitalize(method);
    }

    /** 从 `User::getName` / `com.x.User::getName` 取类简单名。 */
    public static String classFromLambda(String arg) {
        if (arg == null) {
            return null;
        }
        int idx = arg.indexOf("::");
        if (idx <= 0) {
            return null;
        }
        String left = arg.substring(0, idx).trim();
        left = simpleName(left);
        if (left.isEmpty() || !Character.isUpperCase(left.charAt(0))) {
            return null;
        }
        return left;
    }
}