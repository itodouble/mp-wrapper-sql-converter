package top.itodouble.mpsqlwrapperconverter.idea;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import top.itodouble.mpsqlwrapperconverter.core.Dialect;
import org.jetbrains.annotations.NotNull;

/** 插件级设置，持久化在 mp-sql-plugin.xml。 */
// IDEA 2026.3 把 Storage 的 value()/file() 都标成了 @Deprecated(forRemoval=true)，
// 但自定义存盘文件名目前仍只能这么声明；不加 storages 会在运行时报
// "No storage specified for ...MpSqlSettings"。所以保留并抑制提示。
@SuppressWarnings("removal")
@State(name = "MpSqlSettings", storages = @Storage(file = "mp-sql-converter-plugin.xml"))
public class MpSqlSettings implements PersistentStateComponent<MpSqlSettings.State> {

    public static class State {
        /** 全局表前缀，对应 mybatis-plus.global-config.db-config.table-prefix */
        public String tablePrefix = "";
        /** 是否自动补逻辑删除条件 */
        public boolean appendLogicDelete = true;
        /** 目标方言 */
        public String dialect = "MYSQL";
        /** 表名、列名是否加引号 */
        public boolean quoteIdentifiers = false;
        /** 连表时主表别名（MPJ 默认 t） */
        public String mainAlias = "t";
        /** 字符串列名是否按属性名转下划线 */
        public boolean mapStringColumns = true;
    }

    private State state = new State();

    public static MpSqlSettings getInstance() {
        return ApplicationManager.getApplication().getService(MpSqlSettings.class);
    }

    @Override
    public @NotNull State getState() {
        return state;
    }

    @Override
    public void loadState(@NotNull State state) {
        this.state = state;
    }

    public Dialect dialect() {
        return Dialect.of(state.dialect);
    }
}