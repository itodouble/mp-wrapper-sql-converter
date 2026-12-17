package top.itodouble.mpsqlwrapperconverter.core;

/** 命名风格转换：MyBatis-Plus 默认驼峰转下划线。 */
public final class Naming {

    private Naming() {
    }

    public static String camelToSnake(String name) {
        if (name == null || name.isEmpty()) {
            return name;
        }
        StringBuilder sb = new StringBuilder(name.length() + 8);
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c)) {
                boolean prevLowerOrDigit = i > 0
                        && (Character.isLowerCase(name.charAt(i - 1)) || Character.isDigit(name.charAt(i - 1)));
                boolean nextLower = i + 1 < name.length() && Character.isLowerCase(name.charAt(i + 1));
                if (i > 0 && (prevLowerOrDigit || (nextLower && Character.isUpperCase(name.charAt(i - 1))))) {
                    sb.append('_');
                }
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** userMapper / UserMapper / IUserMapper -> User */
    public static String mapperToEntity(String mapperName) {
        if (mapperName == null) {
            return null;
        }
        String n = mapperName;
        if (n.endsWith("Mapper")) {
            n = n.substring(0, n.length() - "Mapper".length());
        }
        if (n.startsWith("I") && n.length() > 1 && Character.isUpperCase(n.charAt(1))) {
            n = n.substring(1);
        }
        if (n.isEmpty()) {
            return null;
        }
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /** 变量名首字母大写：userMapper -> UserMapper */
    public static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public static String decapitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /** User -> user，用于 MPJ join 表默认别名的近似推断。 */
    public static String varStyle(String className) {
        if (className == null || className.isEmpty()) {
            return className;
        }
        int i = 1;
        while (i < className.length() && Character.isUpperCase(className.charAt(i))) {
            i++;
        }
        return className.substring(0, i).toLowerCase() + className.substring(i);
    }
}