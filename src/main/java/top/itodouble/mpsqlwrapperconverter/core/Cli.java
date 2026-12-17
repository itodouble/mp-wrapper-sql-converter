package top.itodouble.mpsqlwrapperconverter.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 命令行入口，方便在没有 IDEA 的场景（脚本、CI、临时验证）直接转换。
 *
 * <pre>
 * java -jar mp2sql.jar --file Demo.java --schema schema.json --dialect mysql
 * java -jar mp2sql.jar --code "userMapper.selectList(new LambdaQueryWrapper&lt;User&gt;().eq(User::getName, \"a\"))"
 * </pre>
 */
public final class Cli {

    public static void main(String[] args) throws Exception {
        String code = null;
        String schemaFile = null;
        String entityOverride = null;
        SqlOptions opt = new SqlOptions();

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--code":
                    code = args[++i];
                    break;
                case "--file":
                    code = new String(Files.readAllBytes(Paths.get(args[++i])), StandardCharsets.UTF_8);
                    break;
                case "--schema":
                    schemaFile = args[++i];
                    break;
                case "--entity":
                    entityOverride = args[++i];
                    break;
                case "--dialect":
                    opt.dialect = Dialect.of(args[++i]);
                    break;
                case "--quote":
                    opt.quoteIdentifiers = true;
                    break;
                case "--no-logic-delete":
                    opt.appendLogicDelete = false;
                    break;
                case "-h":
                case "--help":
                    usage();
                    return;
                default:
                    break;
            }
        }

        if (code == null) {
            usage();
            return;
        }

        SchemaProvider provider = name -> null;
        if (schemaFile != null) {
            Path p = Paths.get(schemaFile);
            provider = JsonSchemaProvider.load(p);
        }

        Statement st = ChainParser.parse(code);
        if (entityOverride != null && !entityOverride.trim().isEmpty()) {
            st.entity = entityOverride.trim();
        }
        SqlResult result = SqlGenerator.generate(st, provider, opt);
        System.err.println("[schema] " + provider.describe() + "  [dialect] " + opt.dialect.label
                + "  [kind] " + result.kindLabel);
        System.out.println(result.toText());
    }

    private static void usage() {
        System.out.println("用法:");
        System.out.println("  --code \"<java 代码片段>\"     直接传入代码");
        System.out.println("  --file <path>               从文件读取代码");
        System.out.println("  --schema <schema.json>      表结构映射（可选）");
        System.out.println("  --entity <Entity>           强制指定实体类名");
        System.out.println("  --dialect mysql|pg|oracle|sqlserver");
        System.out.println("  --quote                     表名/列名加引号");
        System.out.println("  --no-logic-delete           不自动补逻辑删除条件");
    }
}