package top.itodouble.mpsqlwrapperconverter.idea;

import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import top.itodouble.mpsqlwrapperconverter.core.EntitySchema;
import top.itodouble.mpsqlwrapperconverter.core.Naming;
import top.itodouble.mpsqlwrapperconverter.core.SchemaProvider;

import java.util.HashMap;
import java.util.Map;

/**
 * 通过 PSI 读取实体类上的 MyBatis-Plus 注解，得到真实表名与列名。
 * 找不到类或注解时回退到「驼峰转下划线 + 全局表前缀」。
 */
public class PsiSchemaProvider implements SchemaProvider {

    private static final String TABLE_NAME = "com.baomidou.mybatisplus.annotation.TableName";
    private static final String TABLE_FIELD = "com.baomidou.mybatisplus.annotation.TableField";
    private static final String TABLE_ID = "com.baomidou.mybatisplus.annotation.TableId";
    private static final String TABLE_LOGIC = "com.baomidou.mybatisplus.annotation.TableLogic";

    private final Project project;
    private final MpSqlSettings settings;
    private final Map<String, EntitySchema> cache = new HashMap<>();
    private int resolvedCount;

    public PsiSchemaProvider(Project project) {
        this.project = project;
        this.settings = MpSqlSettings.getInstance();
    }

    @Override
    public EntitySchema resolve(String entitySimpleName) {
        if (entitySimpleName == null || entitySimpleName.isEmpty()) {
            return null;
        }
        if (cache.containsKey(entitySimpleName)) {
            return cache.get(entitySimpleName);
        }
        EntitySchema schema = build(entitySimpleName);
        cache.put(entitySimpleName, schema);
        return schema;
    }

    @Override
    public String describe() {
        return "PSI 注解（已解析 " + resolvedCount + " 个实体）";
    }

    private EntitySchema build(String entitySimpleName) {
        PsiClass psiClass = findClass(entitySimpleName);
        if (psiClass == null) {
            EntitySchema fallback = new EntitySchema(entitySimpleName);
            fallback.table = prefix() + Naming.camelToSnake(entitySimpleName);
            return fallback;
        }
        resolvedCount++;

        String table = stringAttr(psiClass.getAnnotation(TABLE_NAME), "value");
        if (table == null || table.isEmpty()) {
            table = prefix() + Naming.camelToSnake(psiClass.getName());
        }
        EntitySchema schema = new EntitySchema(entitySimpleName, table);

        for (PsiField field : psiClass.getAllFields()) {
            if (field.hasModifierProperty(PsiModifier.STATIC)) {
                continue;
            }
            PsiAnnotation tableField = field.getAnnotation(TABLE_FIELD);
            if (tableField != null) {
                Object exist = attr(tableField, "exist");
                if (Boolean.FALSE.equals(exist)) {
                    continue;
                }
            }
            PsiAnnotation tableId = field.getAnnotation(TABLE_ID);
            PsiAnnotation tableLogic = field.getAnnotation(TABLE_LOGIC);

            String column = null;
            if (tableId != null) {
                schema.keyProperty = field.getName();
                column = stringAttr(tableId, "value");
            } else if (tableField != null) {
                column = stringAttr(tableField, "value");
            }
            if (column == null || column.isEmpty()) {
                column = Naming.camelToSnake(field.getName());
            }
            schema.columnMapping.put(field.getName(), column);

            if (tableLogic != null) {
                schema.logicDeleteColumn = column;
                String alive = stringAttr(tableLogic, "value");
                if (alive != null && !alive.isEmpty()) {
                    schema.logicDeleteAliveValue = alive;
                }
                String deleted = stringAttr(tableLogic, "delval");
                if (deleted != null && !deleted.isEmpty()) {
                    schema.logicDeleteDeletedValue = deleted;
                }
            }
        }
        if (!settings.getState().appendLogicDelete) {
            schema.logicDeleteColumn = null;
        }
        return schema;
    }

    private String prefix() {
        String p = settings.getState().tablePrefix;
        return p == null ? "" : p.trim();
    }

    private PsiClass findClass(String simpleName) {
        PsiShortNamesCache cache = PsiShortNamesCache.getInstance(project);
        PsiClass[] classes = cache.getClassesByName(simpleName, GlobalSearchScope.allScope(project));
        if (classes.length == 0) {
            return null;
        }
        PsiClass fallback = null;
        for (PsiClass c : classes) {
            if (fallback == null && !c.isInterface()) {
                fallback = c;
            }
            if (c.getAnnotation(TABLE_NAME) != null) {
                return c;
            }
        }
        return fallback != null ? fallback : classes[0];
    }

    /** 读取注解属性，支持字面量、常量引用与简单拼接。 */
    private Object attr(PsiAnnotation annotation, String name) {
        if (annotation == null) {
            return null;
        }
        PsiAnnotationMemberValue value = annotation.findDeclaredAttributeValue(name);
        if (value == null) {
            return null;
        }
        if (value instanceof PsiLiteralExpression) {
            return ((PsiLiteralExpression) value).getValue();
        }
        try {
            return JavaPsiFacade.getInstance(project).getConstantEvaluationHelper().computeConstantExpression(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String stringAttr(PsiAnnotation annotation, String name) {
        Object v = attr(annotation, name);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v);
        return s.isEmpty() ? null : s;
    }
}