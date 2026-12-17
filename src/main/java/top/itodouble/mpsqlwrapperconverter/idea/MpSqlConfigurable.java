package top.itodouble.mpsqlwrapperconverter.idea;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import top.itodouble.mpsqlwrapperconverter.core.Dialect;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import java.awt.Component;

/** Settings → Tools → MyBatis-Plus SQL */
public class MpSqlConfigurable implements Configurable {

    private JBTextField prefixField;
    private JBTextField aliasField;
    private JBCheckBox logicDeleteBox;
    private JBCheckBox quoteBox;
    private JBCheckBox mapStringBox;
    private JComboBox<Dialect> dialectBox;

    @Override
    public @Nls(capitalization = Nls.Capitalization.Title) String getDisplayName() {
        return "MyBatis-Plus Wrapper To SQL";
    }

    @Nullable
    @Override
    public JComponent createComponent() {
        MpSqlSettings.State s = MpSqlSettings.getInstance().getState();
        prefixField = new JBTextField(s.tablePrefix, 24);
        aliasField = new JBTextField(s.mainAlias, 8);
        logicDeleteBox = new JBCheckBox("自动补逻辑删除条件（@TableLogic）", s.appendLogicDelete);
        quoteBox = new JBCheckBox("表名/列名加引号", s.quoteIdentifiers);
        mapStringBox = new JBCheckBox("字符串列名按属性名转下划线", s.mapStringColumns);

        dialectBox = new JComboBox<>(Dialect.values());
        dialectBox.setSelectedItem(Dialect.of(s.dialect));
        dialectBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                Object text = value instanceof Dialect ? ((Dialect) value).label : value;
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });

        JPanel panel = FormBuilder.createFormBuilder()
                .addLabeledComponent("全局表前缀：", prefixField)
                .addLabeledComponent("默认方言：", dialectBox)
                .addLabeledComponent("连表主表别名：", aliasField)
                .addComponent(logicDeleteBox)
                .addComponent(quoteBox)
                .addComponent(mapStringBox)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        return panel;
    }

    @Override
    public boolean isModified() {
        MpSqlSettings.State s = MpSqlSettings.getInstance().getState();
        Dialect d = (Dialect) dialectBox.getSelectedItem();
        return !safe(s.tablePrefix).equals(prefixField.getText())
                || !safe(s.mainAlias).equals(aliasField.getText())
                || s.appendLogicDelete != logicDeleteBox.isSelected()
                || s.quoteIdentifiers != quoteBox.isSelected()
                || s.mapStringColumns != mapStringBox.isSelected()
                || !safe(s.dialect).equals(String.valueOf(d));
    }

    @Override
    public void apply() throws ConfigurationException {
        MpSqlSettings.State s = MpSqlSettings.getInstance().getState();
        s.tablePrefix = prefixField.getText().trim();
        s.mainAlias = aliasField.getText().trim();
        s.appendLogicDelete = logicDeleteBox.isSelected();
        s.quoteIdentifiers = quoteBox.isSelected();
        s.mapStringColumns = mapStringBox.isSelected();
        Dialect d = (Dialect) dialectBox.getSelectedItem();
        if (d != null) {
            s.dialect = d.name();
        }
    }

    @Override
    public void reset() {
        MpSqlSettings.State s = MpSqlSettings.getInstance().getState();
        prefixField.setText(s.tablePrefix);
        aliasField.setText(s.mainAlias);
        logicDeleteBox.setSelected(s.appendLogicDelete);
        quoteBox.setSelected(s.quoteIdentifiers);
        mapStringBox.setSelected(s.mapStringColumns);
        dialectBox.setSelectedItem(Dialect.of(s.dialect));
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}