package top.itodouble.mpsqlwrapperconverter.core;

/** 目标数据库方言：只影响标识符引用、布尔常量与分页语法。 */
public enum Dialect {

    MYSQL("MySQL", '`', '`', "1", "0"),
    POSTGRESQL("PostgreSQL", '"', '"', "TRUE", "FALSE"),
    ORACLE("Oracle", '"', '"', "1", "0"),
    SQLSERVER("SQL Server", '[', ']', "1", "0");

    public final String label;
    private final char quoteOpen;
    private final char quoteClose;
    public final String trueLiteral;
    public final String falseLiteral;

    Dialect(String label, char quoteOpen, char quoteClose, String t, String f) {
        this.label = label;
        this.quoteOpen = quoteOpen;
        this.quoteClose = quoteClose;
        this.trueLiteral = t;
        this.falseLiteral = f;
    }

    public String quote(String identifier) {
        return quoteOpen + identifier + quoteClose;
    }

    /** 分页子句。pageNumber 从 1 开始。 */
    public String limit(long pageNumber, long pageSize) {
        long offset = Math.max(0, (pageNumber - 1) * pageSize);
        switch (this) {
            case ORACLE:
            case SQLSERVER:
                return "OFFSET " + offset + " ROWS FETCH NEXT " + pageSize + " ROWS ONLY";
            default:
                return "LIMIT " + pageSize + " OFFSET " + offset;
        }
    }

    public static Dialect of(String name) {
        if (name == null) {
            return MYSQL;
        }
        String n = name.trim().toUpperCase().replace("-", "").replace("_", "");
        switch (n) {
            case "PG":
            case "POSTGRES":
            case "POSTGRESQL":
                return POSTGRESQL;
            case "ORACLE":
            case "ORACLEDB":
                return ORACLE;
            case "SQLSERVER":
            case "MSSQL":
                return SQLSERVER;
            default:
                return MYSQL;
        }
    }
}