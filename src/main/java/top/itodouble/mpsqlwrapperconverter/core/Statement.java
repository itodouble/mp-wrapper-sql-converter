package top.itodouble.mpsqlwrapperconverter.core;

import java.util.ArrayList;
import java.util.List;

/** 从一段代码里解析出来的一条待生成 SQL 的语句。 */
public class Statement {

    public enum Kind {
        SELECT("查询"),
        COUNT("计数"),
        PAGE("分页查询"),
        UPDATE("更新"),
        DELETE("删除");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public Kind kind = Kind.SELECT;

    /** 实体简单类名，如 User */
    public String entity;
    /** Mapper 变量名，如 userMapper */
    public String mapper;
    /** Wrapper 类型名，如 LambdaQueryWrapper / MPJLambdaWrapper */
    public String wrapperType;
    /** 是否 MPJ（连表）体系 */
    public boolean mpj;
    /** Wrapper 调用序列（源码顺序） */
    public final List<Call> calls = new ArrayList<>();

    /** selectById / deleteById 的主键实参原文 */
    public String idArg;
    /** 分页参数 */
    public Long pageNumber;
    public Long pageSize;

    /** 解析阶段的告警 */
    public final List<String> notes = new ArrayList<>();

    public boolean isMpj() {
        return mpj;
    }

    public void note(String msg) {
        if (msg != null && !notes.contains(msg)) {
            notes.add(msg);
        }
    }

    @Override
    public String toString() {
        return kind + " entity=" + entity + " mapper=" + mapper + " wrapper=" + wrapperType + " calls=" + calls;
    }
}