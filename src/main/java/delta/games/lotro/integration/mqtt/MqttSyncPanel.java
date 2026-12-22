package delta.games.lotro.integration.mqtt;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Always-visible main-window controls for the same synchronization configuration. */
public final class MqttSyncPanel extends JPanel {
  private static final long serialVersionUID=1L;
  private final PeriodicSyncService service=PeriodicSyncService.getInstance();
  private final JLabel status=new JLabel();
  private final JButton toggle=new JButton();
  private final Runnable listener=this::refresh;
  private boolean attached,disposed;

  public MqttSyncPanel() {
    super(new BorderLayout(8,0));
    setBorder(BorderFactory.createEmptyBorder(2,8,2,8));
    JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));
    JButton settings=new JButton("MQTT settings…");
    settings.addActionListener(e->MqttSettingsDialog.show(SwingUtilities.getWindowAncestor(this)));
    toggle.addActionListener(e->service.toggle(SwingUtilities.getWindowAncestor(this)));
    actions.add(toggle);
    actions.add(settings);
    add(status,BorderLayout.CENTER);
    add(actions,BorderLayout.EAST);
    refresh();
  }

  @Override public void addNotify() {
    super.addNotify();
    // Start only once the main window has been assembled; never from an import dialog.
    SwingUtilities.invokeLater(()-> {
      if(disposed||attached) return;
      attached=true;
      service.addListener(listener);
      service.initialize();
      refresh();
    });
  }

  private void refresh() {
    status.setText("MQTT sync: "+service.status());
    status.setToolTipText(service.details());
    toggle.setText(service.isEnabled()?"Stop sync":"Start sync");
    // Let the current import finish before offering start again after a stop.
    toggle.setEnabled(service.isEnabled()||!service.isBusy());
  }

  public void dispose() {
    disposed=true;
    service.removeListener(listener);
    service.shutdown();
  }
}
