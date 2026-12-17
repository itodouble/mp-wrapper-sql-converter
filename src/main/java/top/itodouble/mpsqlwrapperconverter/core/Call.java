package top.itodouble.mpsqlwrapperconverter.core;

import java.util.ArrayList;
import java.util.List;

/** 一次 Wrapper 方法调用，args 保存原始源码片段（未求值）。 */
public class Call {

    public final String name;
    public final List<String> args = new ArrayList<>();

    public Call(String name) {
        this.name = name;
    }

    public Call(String name, List<String> args) {
        this.name = name;
        if (args != null) {
            this.args.addAll(args);
        }
    }

    public String arg(int i) {
        return i >= 0 && i < args.size() ? args.get(i) : null;
    }

    public int size() {
        return args.size();
    }

    public boolean isEmptyName() {
        return name == null || name.isEmpty();
    }

    @Override
    public String toString() {
        return name + args;
    }
}