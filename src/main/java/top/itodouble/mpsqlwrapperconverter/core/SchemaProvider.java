package top.itodouble.mpsqlwrapperconverter.core;

/** 实体表结构来源。插件里由 PSI 实现，命令行里由 JSON 配置实现。 */
public interface SchemaProvider {

    /** 找不到时返回 null，由调用方降级为默认推断。 */
    EntitySchema resolve(String entitySimpleName);

    /** 供提示信息使用：来源描述 */
    default String describe() {
        return "default";
    }
}