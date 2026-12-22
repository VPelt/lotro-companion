package delta.games.lotro.gui.clientImport;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionListener;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;

/** Compact, native Swing controls; scheduler state is owned by the import dialog. */
final class PeriodicImportControls extends JPanel {
  private static final long serialVersionUID=1L;
  private final JComboBox<String> interval=new JComboBox<>();
  private final JButton toggle=new JButton("Start automatic");
  private final JTextArea status=new JTextArea("Complete a manual MQTT export first.",2,32);

  PeriodicImportControls(ActionListener listener) {
    super(new BorderLayout(0,4));
    setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder("Automatic import"),new EmptyBorder(2,5,4,5)));
    for(int minutes:PeriodicImportSchedule.INTERVALS) interval.addItem(minutes+" min");
    interval.setSelectedIndex(1);
    JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT,5,0));
    JLabel caption=new JLabel("Every");
    caption.setLabelFor(interval);
    actions.add(caption);
    actions.add(interval);
    actions.add(toggle);
    toggle.addActionListener(listener);
    toggle.setEnabled(false);
    add(actions,BorderLayout.NORTH);
    status.setLineWrap(true);
    status.setWrapStyleWord(true);
    status.setEditable(false);
    status.setOpaque(false);
    status.setFocusable(false);
    status.setFont(UIManager.getFont("Label.font"));
    add(status,BorderLayout.SOUTH);
    setToolTipText("Repeats the selected import scope while this window is open. Stops after the current import.");
  }

  int minutes() { return PeriodicImportSchedule.INTERVALS[interval.getSelectedIndex()]; }

  void update(boolean armed,boolean busy,boolean ready,String message,String detail) {
    toggle.setText(armed?"Stop automatic":"Start automatic");
    toggle.setEnabled(armed||(!busy&&ready));
    interval.setEnabled(!armed&&!busy);
    status.setText(message);
    status.setToolTipText(message+(detail==null?"":" — "+detail));
  }
}
