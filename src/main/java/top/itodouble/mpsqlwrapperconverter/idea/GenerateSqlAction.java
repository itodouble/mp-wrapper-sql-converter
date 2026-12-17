package top.itodouble.mpsqlwrapperconverter.idea;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiStatement;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiVariable;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.TypeConversionUtil;
import top.itodouble.mpsqlwrapperconverter.core.*;
import org.jetbrains.annotations.NotNull;

/**
 * 入口动作：选中 Wrapper 代码（或光标停在语句上）→ 生成 SQL。
 */
public class GenerateSqlAction extends AnAction {

    private static final String TITLE = "MyBatis-Plus Wrapper → SQL";
    private static final String BASE_MAPPER = "com.baomidou.mybatisplus.core.mapper.BaseMapper";
    private static final int MAX_CODE_LENGTH = 200_000;

    public GenerateSqlAction() {
        super("生成 SQL（MyBatis-Plus Wrapper）", "把 MyBatis-Plus / MyBatis-Plus-Join 的 Wrapper 代码转换为 SQL", null);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        // 这里要读 Editor / Project，放 EDT 上最稳
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        Editor editor = e.getData(CommonDataKeys.EDITOR);
        Project project = e.getData(CommonDataKeys.PROJECT);
        e.getPresentation().setEnabledAndVisible(editor != null && project != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getData(CommonDataKeys.PROJECT);
        Editor editor = e.getData(CommonDataKeys.EDITOR);
        if (project == null || editor == null) {
            return;
        }
        PsiFile psiFile = PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
        if (!(psiFile instanceof PsiJavaFile)) {
            Messages.showWarningDialog(project, "请在 Java 文件中使用本功能。", TITLE);
            return;
        }

        String code = extractCode(editor, psiFile);
        if (code.trim().isEmpty()) {
            Messages.showWarningDialog(project, "没有取到代码，请选中包含 Wrapper 调用的语句。", TITLE);
            return;
        }

        try {
            Statement statement = ChainParser.parse(code);
            String entityFromPsi = resolveMapperEntity(psiFile, statement.mapper);
            if (entityFromPsi != null) {
                statement.entity = entityFromPsi;
            }
            SqlOptions options = buildOptions();
            SchemaProvider provider = new PsiSchemaProvider(project);
            SqlResult result = SqlGenerator.generate(statement, provider, options);
            new SqlResultDialog(project, statement, result, provider, options).show();
        } catch (RuntimeException ex) {
            Messages.showErrorDialog(project, "解析失败：" + ex.getMessage(), TITLE);
        }
    }

    private SqlOptions buildOptions() {
        MpSqlSettings.State s = MpSqlSettings.getInstance().getState();
        SqlOptions opt = new SqlOptions();
        opt.dialect = Dialect.of(s.dialect);
        opt.quoteIdentifiers = s.quoteIdentifiers;
        opt.appendLogicDelete = s.appendLogicDelete;
        opt.mapStringColumns = s.mapStringColumns;
        if (s.mainAlias != null && !s.mainAlias.trim().isEmpty()) {
            opt.mainAlias = s.mainAlias.trim();
        }
        return opt;
    }

    /** 有选中内容就只看选中；否则从所在代码块开头截到光标所在语句末尾，保证能带上 wrapper 变量声明。 */
    private String extractCode(Editor editor, PsiFile file) {
        int selStart = editor.getSelectionModel().getSelectionStart();
        int selEnd = editor.getSelectionModel().getSelectionEnd();
        String fileText = file.getText();
        if (selEnd > selStart) {
            return safeSubstring(fileText, selStart, selEnd);
        }
        int offset = Math.min(editor.getCaretModel().getOffset(), Math.max(0, fileText.length() - 1));
        PsiElement at = file.findElementAt(offset);
        if (at == null) {
            return "";
        }
        PsiStatement statement = PsiTreeUtil.getParentOfType(at, PsiStatement.class, false);
        PsiElement block = PsiTreeUtil.getParentOfType(at, com.intellij.psi.PsiCodeBlock.class, false);
        int start = block != null ? block.getTextRange().getStartOffset() : 0;
        int end = statement != null ? statement.getTextRange().getEndOffset() : at.getTextRange().getEndOffset();
        if (end <= start) {
            start = Math.max(0, offset - 2000);
            end = Math.min(fileText.length(), offset + 2000);
        }
        return safeSubstring(fileText, start, end);
    }

    private String safeSubstring(String text, int start, int end) {
        int s = Math.max(0, Math.min(start, text.length()));
        int e = Math.max(s, Math.min(end, text.length()));
        if (e - s > MAX_CODE_LENGTH) {
            s = e - MAX_CODE_LENGTH;
        }
        return text.substring(s, e);
    }

    /** userMapper 的类型若（直接或间接）继承 BaseMapper&lt;User&gt;，拿到实体类名。 */
    private String resolveMapperEntity(PsiFile file, String mapperName) {
        if (mapperName == null || mapperName.isEmpty()) {
            return null;
        }
        for (PsiVariable variable : PsiTreeUtil.findChildrenOfType(file, PsiVariable.class)) {
            if (!mapperName.equals(variable.getName())) {
                continue;
            }
            PsiType type = variable.getType();
            if (!(type instanceof PsiClassType)) {
                continue;
            }
            // resolveGenerics 同时给出继承链上已确定的类型实参，靠它替换掉 CommonMapper<T> 里的 T
            PsiClassType.ClassResolveResult resolved = ((PsiClassType) type).resolveGenerics();
            PsiClass mapperClass = resolved.getElement();
            if (mapperClass == null) {
                continue;
            }
            return findBaseMapperEntity(mapperClass, resolved.getSubstitutor(), 0);
        }
        return null;
    }

    /**
     * 沿 extends 链上溯找 BaseMapper，一路替换类型变量。
     * 少了替换就会把 {@code interface CommonMapper<T> extends BaseMapper<T>} 里的 T 当成实体名。
     */
    private String findBaseMapperEntity(PsiClass psiClass, PsiSubstitutor substitutor, int depth) {
        if (psiClass == null || depth > 6) {
            return null;
        }
        for (PsiClassType superType : psiClass.getExtendsListTypes()) {
            PsiClass superClass = superType.resolve();
            if (superClass == null) {
                continue;
            }
            PsiSubstitutor superSubstitutor =
                    TypeConversionUtil.getClassSubstitutor(superClass, psiClass, substitutor);
            if (superSubstitutor == null) {
                superSubstitutor = substitutor;
            }
            if (BASE_MAPPER.equals(superClass.getQualifiedName())) {
                PsiType[] params = superType.getParameters();
                if (params.length == 1) {
                    PsiType actual = superSubstitutor.substitute(params[0]);
                    if (actual instanceof PsiClassType) {
                        PsiClass entity = ((PsiClassType) actual).resolve();
                        // 没替换成功时 actual 仍是类型参数，此时宁可不给结论，让上层保留自己推断的实体
                        if (entity != null && !(entity instanceof PsiTypeParameter)) {
                            return entity.getName();
                        }
                    }
                }
            }
            String entity = findBaseMapperEntity(superClass, superSubstitutor, depth + 1);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }
}