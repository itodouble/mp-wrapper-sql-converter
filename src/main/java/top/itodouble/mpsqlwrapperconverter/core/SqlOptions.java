package top.itodouble.mpsqlwrapperconverter.core;

/** 生成选项。 */
public class SqlOptions {

    public Dialect dialect = Dialect.MYSQL;
    /** true：字面量直接内联进 SQL；false：全部用 ? 占位并输出参数表 */
    public boolean inlineValues = true;
    /** 是否为表名/列名加引号 */
    public boolean quoteIdentifiers = false;
    /** 关键字大写 */
    public boolean uppercaseKeywords = true;
    /** 连表时主表别名，MPJ 默认为 t */
    public String mainAlias = "t";
    /** 非连表时是否给主表加别名 */
    public boolean aliasWhenSingleTable = false;
    /** 字符串型列名（QueryWrapper 写法）是否按属性名转下划线 */
    public boolean mapStringColumns = true;
    /** 逻辑删除条件是否自动补 where deleted = 0 */
    public boolean appendLogicDelete = true;
    /** 每层缩进 */
    public String indent = "  ";
    /** 是否在 SQL 中输出行内注释说明来源 */
    public boolean appendSourceComment = true;

    public SqlOptions copy() {
        SqlOptions o = new SqlOptions();
        o.dialect = dialect;
        o.inlineValues = inlineValues;
        o.quoteIdentifiers = quoteIdentifiers;
        o.uppercaseKeywords = uppercaseKeywords;
        o.mainAlias = mainAlias;
        o.aliasWhenSingleTable = aliasWhenSingleTable;
        o.mapStringColumns = mapStringColumns;
        o.appendLogicDelete = appendLogicDelete;
        o.indent = indent;
        o.appendSourceComment = appendSourceComment;
        return o;
    }
}