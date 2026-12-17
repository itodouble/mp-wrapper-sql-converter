# MyBatis-Plus Wrapper → SQL（IDEA 插件）

把代码里的 MyBatis-Plus / MyBatis-Plus-Join 条件构造器，直接翻译成能在 Navicat、DataGrip、DBeaver 或命令行里跑的 SQL。

```java
// 光标停在这段上 → Alt+Shift+M
LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
wrapper.like(User::getName, "tom")
       .eq(User::getDeptId, 3)
       .orderByDesc(User::getCreateTime);
return userMapper.selectPage(new Page<>(2, 10), wrapper);
```

```sql
SELECT *
FROM sys_user
WHERE user_name LIKE '%tom%'
  AND dept_id = 3
  AND deleted = 0
ORDER BY create_time DESC
LIMIT 10 OFFSET 10
```

表名、列名不是猜的：读实体类上的 `@TableName` / `@TableField` / `@TableId` / `@TableLogic`。

- 插件 ID：`top.itodouble.mpsqlwrapperconverter`，版本 `1.0.1`
- 兼容：`since-build=223`（IDEA 2022.3 起），**不设 `until-build`**，新版 IDE 直接装
- 当前开发环境：IDEA 2026.3.1（build 263）+ JDK 25

---

## 一、构建

仓库里只有 `pom.xml` 一条构建路径：**Maven + 你本机装的那套 IDEA 的 jar**（不联网下 SDK，不引入 Gradle，也没有任何包装脚本）。

```bat
cd mp-sql-converter
mvn package
```

前置只有两条：`mvn` 在 PATH 里；`JAVA_HOME` 指向能读 IDEA 平台 jar 的 JDK（当前是 `C:\dev-tools\java\jdk-25.0.3`，与 IDEA 内置的 JBR 25 对齐）。

产物：`target/mybatis-plus-wrapper-sql-converter.jar` → `Settings → Plugins → ⚙ → Install Plugin from Disk` 选中它 → 重启 IDE。

### IDEA 目录怎么找

`pom.xml` 里的 `<idea.home>` 默认写的是 `C:\dev-tools\jetbrains\IntelliJ IDEA 2`。换机器时按这个顺序覆盖：

1. 命令行 `-Didea.home="..."`（优先级最高）
2. 环境变量 `IDEA_HOME`
3. pom 里的默认值
4. antrun 里的兜底探测：Maven 自身位置反推（`<IDEA>\plugins\maven-plugin\lib\maven3` 往上四层）、Toolbox 的 `apps\IDEA*\**`、`C:\Program Files\JetBrains\IntelliJ IDEA*`、`/Applications/IDEA*.app`、`/opt/idea*`

```bat
mvn -Didea.home="C:\Program Files\JetBrains\IntelliJ IDEA 2026.3" package
```

找不到会**立刻失败**并提示用 `-Didea.home` 指定，不会编到一半才报错。

### 构建是怎么做的

`maven-compiler-plugin` 被 skip，编译交给 `maven-antrun-plugin`：用 `<fileset>` 把 `${idea.home}/lib/**/*.jar` 和 `plugins/java/lib/**/*.jar` 全量拼成 classpath 交给 `javac`，所以 Maven 侧永远不会缺类。

但 **IDEA 编辑器只认 pom 里声明的依赖**，所以 pom 里另外把真正用到的 19 个平台 jar 逐个声明成 `system` 依赖（`util-8`、`util`、`util_rt`、`core`、`core.ui`、`editor`、`editor.ui`、`ide`、`ide.core`、`projectModel`、`lang*`、`plugins/java/lib` 下的 `java.psi` / `java.frontback.psi` / `java.indexing`，以及 IDE 自带的 `annotations`）。改完 pom 记得 `Reload All Maven Projects`。

### 关于 JDK

- **跑 Maven 的 JDK 要够新**，能读 IDEA 的平台 jar（2026.3 跑在 JBR 25）。否则报 `class file has wrong version 65.0, should be 61.0`。先 `mvn -v` 看 `Java version`；不够新就把 `JAVA_HOME` 指到 IDE 自带的 `jbr` 再跑。
- **字节码版本跟着这个 JDK 走**（`java.release=${java.specification.version}`，当前是 25）。想压低用 `-Djava.release=17`，但别低于平台 jar 的版本，否则回到上一条。
- 在 IDEA 里点 Maven 面板跑也行，但要先把 `Settings → Build Tools → Maven → Runner → JRE` 指到 IDE 的 jbr。

---

## 二、在 IDEA 里怎么用

1. 光标停在 Wrapper 语句上（或选中若干行），按 `Alt+Shift+M`；也可以编辑器右键菜单 → `生成 SQL（MyBatis-Plus Wrapper）`，或 `Alt+Insert` → 同一项。
2. 弹窗显示 SQL，可实时切换：方言、`参数化`、`标识符加引号`、`补逻辑删除`。
3. 点「复制 SQL」写进剪贴板（参数表和提示会一起复制成注释）。

**为什么不用手动全选？** 没选中时，插件从光标所在代码块的开头截到光标所在语句末尾——这样 `wrapper` 的声明和后续 `.eq(...)` 赋值都能被看到。选中了则只解析选中部分。

**设置项**：`Settings → Tools → MyBatis-Plus Wrapper To SQL`

| 设置 | 作用 |
| --- | --- |
| 全局表前缀 | 对应 `mybatis-plus.global-config.db-config.table-prefix` |
| 默认方言 | MySQL / PostgreSQL / Oracle / SQL Server |
| 连表主表别名 | MPJ 习惯默认 `t` |
| 自动补逻辑删除 | 识别 `@TableLogic` 后自动加条件 |
| 表名/列名加引号 | 按方言用 `` ` `` / `"` / `[]` |
| 字符串列名驼峰转下划线 | `QueryWrapper.eq("deptId", 1)` 是否转成 `dept_id` |

设置写在 IDE 配置目录下的 `mp-sql-converter-plugin.xml`。

---

## 三、支持的写法

| 分类 | 支持内容 |
| --- | --- |
| Wrapper | `QueryWrapper`、`LambdaQueryWrapper`、`UpdateWrapper`、`LambdaUpdateWrapper`，以及 `Wrappers.lambdaQuery()` / `Wrappers.<User>lambdaQuery()` 工厂写法 |
| 结束方法 | `selectList`、`selectOne`、`selectCount`、`selectMaps`、`selectObjs`、`selectPage`、`selectMapsPage`、`selectById`、`selectBatchIds`、`update`、`delete`、`deleteById` |
| 条件 | `eq/ne/gt/ge/lt/le`、`like/notLike/likeLeft/likeRight`、`between/notBetween`、`in/notIn`、`isNull/isNotNull`、`exists/notExists`、`apply`、`last`、`or()`、`and(...)`、`or(...)`、`not(...)`、`nested(...)` |
| 其它 | `select`、`groupBy`、`having`、`orderBy/orderByAsc/orderByDesc`、`set`、`setSql` |
| MPJ 连表 | `selectAll`、`select`、`selectAs`、`leftJoin` / `rightJoin` / `innerJoin` / `fullJoin` / `join`（含别名重载）、`on` |
| 方言 | MySQL、PostgreSQL、Oracle、SQL Server |

带条件的重载（`eq(boolean condition, ...)`）会识别首参：字面量 `false` 直接丢掉该条件，其它表达式按成立处理并在提示里说明。

---

## 四、生成规则

- **值**：字符串、数字、布尔、`null` 直接内联，字符串做 `'` 转义（MySQL 额外转义反斜杠）；变量、`LocalDate.now()`、枚举常量这类静态分析取不到的值，输出 `?` 并在参数表里列出表达式原文。
- **参数化版**：所有值都变 `?`，按出现顺序编号，方便对照 PreparedStatement。
- **表名**：`@TableName` > 全局表前缀 + 类名转下划线。
- **列名**：`@TableField` / `@TableId` 的 `value` > 驼峰转下划线；`@TableField(exist = false)` 跳过。
- **实体推断**：`userMapper` 的类型若（直接或间接，最多 6 层）继承 `BaseMapper<User>`，自动取 `User`；推断不出时用 `--entity` 指定。
- **连表**：主表别名取设置项（默认 `t`），附表默认取类名首字母小写（`Address` → `address`），列自动加前缀。
- **逻辑删除**：识别 `@TableLogic`，查询自动补 `deleted = 0`；`delete` 会翻译成 `UPDATE ... SET deleted = 1`，因为 MP 开着逻辑删除时并不会真 DELETE。可关掉。
- **分页**：`new Page<>(2, 10)` → `LIMIT 10 OFFSET 10`；Oracle / SQL Server 用 `OFFSET ... ROWS FETCH NEXT ... ROWS ONLY`。

---

## 五、明确的边界

1. **只做静态分析**：`wrapper.eq(User::getId, id)` 里的 `id` 是运行时值，插件给 `?`，不会替你猜值。
2. **`update(entity, wrapper)` 的 SET 取不到**：字段值在实体对象里，输出 `/* field = ? */` 并提示手工补；想精确就改用 `UpdateWrapper.set(...)`。
3. **不覆盖**：XML 里的动态 SQL、`@Select` 手写 SQL、Service 层封装（`userService.list(...)`）、自定义 `AbstractWrapper` 子类扩展。
4. **字符串列名**：默认按「属性名转下划线」，`"u.name"` 这种带前缀的原样保留；项目关了驼峰映射就去设置里取消勾选。
5. **连表别名**：MPJ 各版本默认别名规则略有差异，结果与实际不符时直接改 SQL 或调设置项。
6. **分页参数是变量时**（`new Page<>(page, size)`）按 `page=1,size=10` 生成并给出提示。

---

## 六、命令行用法

pom 产出的插件 jar 里包含整个 `core` 包，本身不依赖 IntelliJ，所以直接用同一个 jar 就能跑命令行，**不需要单独打一个 CLI jar**：

```bat
java -cp target\mybatis-plus-wrapper-sql-converter.jar top.itodouble.mpsqlwrapperconverter.core.Cli ^
     --code "userMapper.selectList(new LambdaQueryWrapper<User>().eq(User::getName, \"tom\"))"
```

| 参数 | 说明 |
| --- | --- |
| `--code "<java 片段>"` | 直接传代码 |
| `--file <path>` | 从文件读代码（UTF-8） |
| `--schema <schema.json>` | 表结构映射，可选；不给就按类名/属性名猜 |
| `--entity <Entity>` | 强制指定实体类名 |
| `--dialect mysql\|pg\|oracle\|sqlserver` | 目标方言，别名 `postgres` / `mssql` 等也认 |
| `--quote` | 表名、列名加引号 |
| `--no-logic-delete` | 不自动补逻辑删除条件 |
| `-h` / `--help` | 用法 |

`schema.json` 的结构（`entities` 里的键就是实体简单类名）：

```json
{
  "defaults": { "tablePrefix": "sys_" },
  "entities": {
    "User": {
      "table": "sys_user",
      "key": "id",
      "logicDelete": "deleted",
      "columns": { "name": "user_name", "deptId": "dept_id" }
    }
  }
}
```

`table` 省略时按 `tablePrefix + 驼峰转下划线` 推；`columns` 里没列出的属性同样按驼峰转下划线补。

---

## 七、工程结构

```
mp-sql-converter/
├── src/main/java/top/itodouble/mpsqlwrapperconverter/
│   ├── core/                       # 纯 Java 内核，零 IntelliJ 依赖
│   │   ├── ChainParser.java        # 源码文本 → Statement（Wrapper 调用序列）
│   │   ├── SqlGenerator.java       # Statement + 表结构 → SQL（内联/参数化两遍）
│   │   ├── EntitySchema.java       # 实体 → 表/列/逻辑删除/主键
│   │   ├── SchemaProvider.java     # 表结构来源抽象（PSI / JSON）
│   │   ├── JsonSchemaProvider.java # schema.json 来源
│   │   ├── Json.java               # 极简 JSON 解析
│   │   ├── Naming.java             # 驼峰/下划线互转
│   │   ├── Dialect.java            # 方言：引号、布尔字面量、分页
│   │   ├── SqlOptions.java         # 生成选项
│   │   ├── SqlResult.java          # 结果：内联 SQL / 参数化 SQL / 参数 / 提示
│   │   ├── Statement.java / Call.java
│   │   └── Cli.java                # 命令行入口
│   └── idea/                       # 插件层
│       ├── GenerateSqlAction.java  # 取代码、推实体、触发弹窗
│       ├── PsiSchemaProvider.java  # 读 @TableName / @TableField / @TableId / @TableLogic
│       ├── SqlResultDialog.java    # 结果弹窗（实时重算 + 复制）
│       ├── MpSqlSettings.java      # 持久化设置（applicationService）
│       └── MpSqlConfigurable.java  # 设置页
├── src/main/resources/META-INF/plugin.xml
└── pom.xml
```

内核不依赖 IntelliJ，可以挂到别的入口上（Web 页面、Maven 插件、CI 里的 SQL 审查）。

**要加一条新的 Wrapper 方法**：在 `SqlGenerator.collect()` 的 `switch (c.name)` 加分支，用现成的 `col(...)` / `val(...)` 拼片段塞进 `where` / `selectParts` / `orderBy` 等容器，再用命令行 `--code` 跑一条即时验证。

---

## 八、排错

### 打开工程后 `com.intellij.*` 一片红

原因：Maven 编译走 antrun 的全量 jar classpath，编辑器只认 **pom 里声明的依赖**，两套 classpath 不同。现在 pom 已声明 19 个，正常情况 `Reload All Maven Projects` 就好；还红就 `File → Invalidate Caches → Just restart`。

IDEA 2022.3 之后平台被打散成 `intellij.platform.*` 模块化 jar，一个功能（PSI、Editor、Settings）分散在好几个 jar 里，所以「挂一个 lib 目录」的老办法在 2026.3 会漏类。以后再缺什么，就在 pom 的 `<dependencies>` 里补一行对应的 jar（pom 顶部有注释说明怎么找）。

### `@Storage` 报红 / 运行时报 `No storage specified for ...MpSqlSettings`

2026.3 把 `Storage.value()` 和 `Storage.file()` 都标成了 `@Deprecated(forRemoval = true)`，但自定义存盘文件名目前仍然只能这么声明。两个要点：

1. **`storages` 不能省**，省了启动时的 `ComponentStoreImpl` 会直接 assert 失败；
2. 写法用 `@State(name = "...", storages = @Storage(file = "..."))`，并在类上加 `@SuppressWarnings("removal")` 抑制废弃提示。

### `class file has wrong version ...`

跑 Maven 的 JDK 比 IDEA 的平台 jar 旧。`mvn -v` 看 `Java version`，不够新就 `set JAVA_HOME=<IDEA>\jbr` 再跑，或者把 `Settings → Build Tools → Maven → Runner → JRE` 选成 IDE 的 jbr。

### 找不到 IDEA 安装目录

`mvn -Didea.home="..." package`。不知道装在哪：IDEA → `Help → About`，`Installation folder` 那一行就是；Toolbox 安装的通常在 `%LOCALAPPDATA%\JetBrains\Toolbox\apps\IDEA-U\ch-0\<版本>`。

### 插件装上后菜单里没有

`Settings → Plugins` 确认 `MyBatis-Plus Wrapper To SQL Converter` 已启用；快捷键冲突时用右键菜单或 `Alt+Insert` 里的同名项。

### 为什么没有 `build.gradle.kts` / `gradle.properties`

Gradle 这条路在这台机器上走不通：Gradle 9 删了 `DefaultArtifactPublicationSet`，`org.jetbrains.intellij` 1.x 直接崩；2.x 又要求 Gradle 8.5+ 和独立 JDK 17。而且 `gradle.properties` 会被 IDEA 自动加载，残留的 `org.gradle.*` 参数容易把人带偏。需要 `runIde` 调试时再临时加回来，注意别写 `java { toolchain { ... } }`。