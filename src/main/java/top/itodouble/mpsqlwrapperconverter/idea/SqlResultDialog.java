package top.itodouble.mpsqlwrapperconverter.idea;

import com.intellij.openapi.project.Project;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;

import com.intellij.openapi.ui.DialogWrapper;
import top.itodouble.mpsqlwrapperconverter.core.Dialect;
import top.itodouble.mpsqlwrapperconverter.core.SchemaProvider;
import top.itodouble.mpsqlwrapperconverter.core.SqlGenerator;
import top.itodouble.mpsqlwrapperconverter.core.SqlOptions;
import top.itodouble.mpsqlwrapperconverter.core.SqlResult;
import top.itodouble.mpsqlwrapperconverter.core.Statement;
import org.jetbrains.annotations.Nullable;

/** 结果弹窗：可切换方言/参数化/引号/逻辑删除，实时重算，确认即复制。 */
public class SqlResultDialog extends DialogWrapper {

    private final Statement statement;
    private final SchemaProvider provider;
    private final SqlOptions baseOptions;

    private JTextArea textArea;
    private JComboBox<Dialect> dialectBox;
    private JCheckBox parameterizedBox;
    private JCheckBox quoteBox;
    private JCheckBox logicDeleteBox;

    public SqlResultDialog(Project project, Statement statement, SqlResult result,
                           SchemaProvider provider, SqlOptions options) {
        super(project, true);
        this.statement = statement;
        this.provider = provider;
        this.baseOptions = options;
        setTitle("MyBatis-Plus Wrapper → SQL");
        setModal(true);
        init();
        setOKButtonText("复制 SQL");
        refresh();
        if (result != null && result.sql != null && result.sql.isEmpty()) {
            textArea.setText("未能生成 SQL，请检查选中的代码是否包含 Wrapper 调用。");
        }
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        textArea = new JTextArea();
        textArea.setEditable(false);
        textArea.setLineWrap(false);
        textArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        textArea.setTabSize(2);
        textArea.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        JScrollPane scroll = new JScrollPane(textArea);
        scroll.setPreferredSize(new Dimension(940, 500));

        JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
        dialectBox = new JComboBox<>(Dialect.values());
        dialectBox.setSelectedItem(baseOptions.dialect);
        dialectBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                Object text = value instanceof Dialect ? ((Dialect) value).label : value;
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        parameterizedBox = new JCheckBox("参数化", false);
        quoteBox = new JCheckBox("标识符加引号", baseOptions.quoteIdentifiers);
        logicDeleteBox = new JCheckBox("补逻辑删除", baseOptions.appendLogicDelete);

        options.add(new JLabel("方言:"));
        options.add(dialectBox);
        options.add(parameterizedBox);
        options.add(quoteBox);
        options.add(logicDeleteBox);

        dialectBox.addActionListener(e -> refresh());
        parameterizedBox.addActionListener(e -> refresh());
        quoteBox.addActionListener(e -> refresh());
        logicDeleteBox.addActionListener(e -> refresh());

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(options, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private void refresh() {
        SqlOptions opt = baseOptions.copy();
        opt.dialect = (Dialect) dialectBox.getSelectedItem();
        opt.quoteIdentifiers = quoteBox.isSelected();
        opt.appendLogicDelete = logicDeleteBox.isSelected();

        SqlResult result = SqlGenerator.generate(statement, provider, opt);
        boolean parameterized = parameterizedBox.isSelected();
        textArea.setText(format(result, parameterized));
        textArea.setCaretPosition(0);
    }

    private String format(SqlResult r, boolean parameterized) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- ").append(r.kindLabel);
        if (r.entity != null) {
            sb.append("   entity=").append(r.entity);
        }
        if (r.table != null) {
            sb.append("   table=").append(r.table);
        }
        sb.append('\n');
        sb.append(parameterized ? r.parameterizedSql : r.sql);

        if (!r.params.isEmpty()) {
            sb.append("\n\n-- 参数（按 ? 顺序）\n");
            for (int i = 0; i < r.params.size(); i++) {
                sb.append("--   ").append(i + 1).append(": ").append(r.params.get(i)).append('\n');
            }
        }
        if (!r.notes.isEmpty()) {
            sb.append('\n');
            for (String note : r.notes) {
                sb.append("-- 提示: ").append(note).append('\n');
            }
        }
        return sb.toString();
    }

    @Override
    protected void doOKAction() {
        String text = textArea.getText();
        Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(text), null);
        super.doOKAction();
    }
}