package delta.games.lotro.integration.mqtt;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Native Swing settings and a non-publishing broker connection test. */
public final class MqttSettingsDialog {
  private MqttSettingsDialog() {}

  public static void show(Window owner) { show(owner,false); }

  static void show(Window owner,boolean enableOnOpen) {
    if(!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(()->show(owner,enableOnOpen));
      return;
    }
    MqttSettings initial;
    String initialError="";
    try { initial=MqttSettings.load(); }
    catch(Exception ex) {
      initial=MqttSettings.defaults();
      initialError="Could not read the previous MQTT settings. Review before saving.";
    }
    JDialog dialog=new JDialog(owner,"Home Assistant · MQTT synchronization",Dialog.ModalityType.APPLICATION_MODAL);
    dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    SettingsPanel panel=new SettingsPanel(dialog,enableOnOpen?initial.withEnabled(true):initial,initialError);
    dialog.setContentPane(panel);
    dialog.getRootPane().setDefaultButton(panel.save);
    dialog.addWindowListener(new WindowAdapter() {
      @Override public void windowClosed(WindowEvent e) { panel.password.setText(""); }
    });
    dialog.pack();
    // Keep the action buttons visible on smaller laptop screens.
    java.awt.GraphicsConfiguration screen=dialog.getGraphicsConfiguration();
    java.awt.Rectangle usable=screen.getBounds();
    Insets insets=java.awt.Toolkit.getDefaultToolkit().getScreenInsets(screen);
    int availableHeight=usable.height-insets.top-insets.bottom-24;
    dialog.setSize(dialog.getWidth(),Math.min(dialog.getHeight(),availableHeight));
    dialog.setMinimumSize(new java.awt.Dimension(Math.min(dialog.getWidth(),500),Math.min(dialog.getHeight(),420)));
    dialog.setLocationRelativeTo(owner);
    dialog.setVisible(true);
  }

  private static final class SettingsPanel extends JPanel {
    private static final long serialVersionUID=1L;
    private final JDialog dialog;
    private final JCheckBox enabled=new JCheckBox("Enable periodic import and MQTT forwarding");
    private final JCheckBox extended=new JCheckBox("Include extra character data");
    private final JTextArea scopeHint=hintArea();
    private final JTextField broker=new JTextField(28);
    private final JTextField username=new JTextField(24);
    private final JPasswordField password=new JPasswordField(24);
    private final JComboBox<Integer> interval=new JComboBox<>();
    private final boolean serviceOwned=PeriodicSyncService.getInstance().isServiceOwned();
    private final JComboBox<String> profile=new JComboBox<>(new String[]{"legacy","canonical"});
    private final JTextArea characterHint=hintArea();
    private final JTextArea securityHint=hintArea();
    private final JTextArea credentialHint=hintArea();
    private final JTextArea testStatus=statusArea("Not tested");
    private final JTextArea exportStatus=statusArea("");
    private final JButton details=new JButton("Details…");
    private final JButton test=new JButton("Test connection");
    private final JButton save=new JButton("Save");
    private final JButton cancel=new JButton("Cancel");
    private final JButton forget=new JButton("Forget password");
    private final List<JComponent> inputs=new ArrayList<>();

    SettingsPanel(JDialog dialog,MqttSettings settings,String initialError) {
      super(new BorderLayout(0,12));
      this.dialog=dialog;
      setBorder(new EmptyBorder(16,18,14,18));
      JLabel heading=new JLabel("MQTT synchronization");
      heading.setFont(heading.getFont().deriveFont(Font.BOLD,heading.getFont().getSize2D()+5f));
      JPanel top=new JPanel(new BorderLayout(0,6));
      top.add(heading,BorderLayout.NORTH);
      top.add(enabled,BorderLayout.SOUTH);
      add(top,BorderLayout.NORTH);

      enabled.setSelected(settings.enabled);
      extended.setSelected(settings.extended);
      profile.setSelectedItem(settings.exportProfile);
      profile.setToolTipText("Legacy: existing retained snapshots. Canonical: B3 observations and confirmed application ACK; requires approved local crosswalk.");
      extended.setToolTipText("Include character wallet, skills, titles, emotes, travel destinations and birds. No account data.");
      scopeHint.setText("Wallet, skills, titles, emotes, travel destinations and birds. Only newly imported files.");
      broker.setText(settings.broker);
      username.setText(settings.username);
      for(int minutes:MqttSettings.INTERVALS) interval.addItem(minutes);
      interval.setSelectedItem(serviceOwned?SingleProcessServiceLoop.INTERVAL_MINUTES:settings.intervalMinutes);
      characterHint.setText("Automatically detects the character in the running LOTRO client. If several clients are open, waits instead of guessing.");

      JPanel content=new JPanel();
      content.setLayout(new BoxLayout(content,BoxLayout.Y_AXIS));
      JPanel connection=section("Broker connection");
      row(connection,0,"Broker URI",broker);
      row(connection,1,"Username",username);
      row(connection,2,"Password (session only)",password);
      row(connection,3,"",credentialsPanel());
      row(connection,4,"",securityHint);
      content.add(connection);
      content.add(Box.createVerticalStrut(10));

      JPanel target=section("Periodic import");
      row(target,0,serviceOwned?"Service interval (minutes)":"Interval (minutes)",interval);
      row(target,1,"Character",characterHint);
      row(target,2,"Export scope",extended);
      row(target,3,"",scopeHint);
      row(target,4,"Export profile",profile);
      content.add(target);
      content.add(Box.createVerticalStrut(10));
      JPanel status=section("Status");
      row(status,0,"Connection test",testStatus);
      JPanel exportRow=new JPanel(new BorderLayout(8,0));
      exportRow.add(exportStatus,BorderLayout.CENTER);
      exportRow.add(details,BorderLayout.EAST);
      row(status,1,"Export status",exportRow);
      content.add(status);
      JScrollPane scroll=new JScrollPane(content,ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
          ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
      scroll.setBorder(BorderFactory.createEmptyBorder());
      scroll.getVerticalScrollBar().setUnitIncrement(16);
      add(scroll,BorderLayout.CENTER);

      JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));
      actions.add(test);
      actions.add(cancel);
      actions.add(save);
      add(actions,BorderLayout.SOUTH);
      inputs.addAll(Arrays.asList(enabled,extended,broker,username,password,interval,forget,profile));

      DocumentListener changed=new DocumentListener() {
        public void insertUpdate(DocumentEvent e) { updateInputs(); }
        public void removeUpdate(DocumentEvent e) { updateInputs(); }
        public void changedUpdate(DocumentEvent e) { updateInputs(); }
      };
      for(JTextField field:Arrays.asList(broker,username,password))
        field.getDocument().addDocumentListener(changed);
      enabled.addActionListener(e->updateInputs());
      extended.addActionListener(e->updateInputs());
      interval.addActionListener(e->updateInputs());
      profile.addActionListener(e->updateInputs());
      forget.setToolTipText("Clear entered and remembered session password; environment variable is unchanged.");
      forget.addActionListener(e->{
        MqttSessionCredentials.forget();
        password.setText("");
        updateInputs();
      });
      test.addActionListener(e->testConnection());
      details.addActionListener(e->{
        JTextArea statusText=new JTextArea(HomeAssistantMqttExport.getLastResult(),12,45);
        statusText.setLineWrap(true);
        statusText.setWrapStyleWord(true);
        statusText.setEditable(false);
        statusText.setCaretPosition(0);
        JOptionPane.showMessageDialog(dialog,new JScrollPane(statusText),"Last MQTT export",JOptionPane.INFORMATION_MESSAGE);
      });
      save.addActionListener(e->saveSettings());
      cancel.addActionListener(e->dialog.dispose());
      updateInputs();
      refreshExportStatus();
      if(!initialError.isEmpty()) showStatus(initialError,false);
    }

    private void refreshExportStatus() {
      exportStatus.setText(HomeAssistantMqttExport.getSummary());
      exportStatus.setToolTipText(HomeAssistantMqttExport.getStatusTooltip());
    }

    private JPanel credentialsPanel() {
      JPanel panel=new JPanel(new BorderLayout(8,0));
      panel.add(credentialHint,BorderLayout.CENTER);
      panel.add(forget,BorderLayout.EAST);
      return panel;
    }

    private MqttSettings current() {
      return new MqttSettings(enabled.isSelected(),broker.getText(),username.getText(),extended.isSelected(),(Integer)interval.getSelectedItem(),(String)profile.getSelectedItem(),null);
    }

    private void updateInputs() {
      MqttSettings settings=current();
      if(settings.broker.startsWith("tcp://"))
        securityHint.setText("Unencrypted TCP: use only on a trusted local network.");
      else if(settings.broker.startsWith("ssl://"))
        securityHint.setText("TLS: broker certificate and host name are verified.");
      else securityHint.setText("Example: ssl://broker:8883 or tcp://broker:1883");
      char[] entered=password.getPassword();
      boolean hasEntered=entered.length>0;
      Arrays.fill(entered,'\0');
      if(settings.username.isEmpty()) credentialHint.setText("No username: anonymous connection");
      else if(hasEntered) credentialHint.setText("Entered password is kept only until exit.");
      else if(MqttSessionCredentials.hasSession(settings)) credentialHint.setText("Session password available.");
      else if(System.getenv("LOTRO_MQTT_PASSWORD")!=null&&!System.getenv("LOTRO_MQTT_PASSWORD").isEmpty())
        credentialHint.setText("Using LOTRO_MQTT_PASSWORD from environment.");
      else credentialHint.setText("Enter password or set LOTRO_MQTT_PASSWORD.");
      testStatus.setText("Not tested for current fields");
      testStatus.setToolTipText(null);
    }

    private void saveSettings() {
      MqttSettings settings=current();
      char[] entered=password.getPassword();
      try {
        if(entered.length>0&&settings.username.isEmpty()) throw new IllegalArgumentException("Enter a username or clear the password.");
        if(settings.exportProfile.equals("canonical")) {
          try {
            settings=new MqttSettings(settings.enabled,settings.broker,settings.username,settings.extended,settings.intervalMinutes,
                settings.exportProfile,CanonicalProfile.load());
          } catch(Exception ex) { throw new IllegalArgumentException("Canonical crosswalk missing/invalid. See MQTT setup documentation."); }
        }
        if(settings.enabled) settings.validateSync();
        else if(!settings.broker.isEmpty()) settings.validateConnection();
        settings.save();
        MqttSessionCredentials.remember(settings,entered);
        PeriodicSyncService.getInstance().settingsSaved(settings);
        password.setText("");
        dialog.dispose();
      } catch(IllegalArgumentException ex) {
        showStatus(ex.getMessage(),false);
      } catch(Exception ex) {
        showStatus("Could not save settings. Check the user settings directory.",false);
      } finally { Arrays.fill(entered,'\0'); }
    }

    private void testConnection() {
      final MqttSettings settings=current();
      try { settings.validateConnection(); }
      catch(IllegalArgumentException ex) { showStatus(ex.getMessage(),false); return; }
      char[] entered=password.getPassword();
      if(entered.length>0&&settings.username.isEmpty()) {
        Arrays.fill(entered,'\0');
        showStatus("Enter a username or clear the password.",false);
        return;
      }
      final char[] secret=entered.length==0?MqttSessionCredentials.resolve(settings):entered;
      setBusy(true);
      testStatus.setText("Connecting…");
      new SwingWorker<Void,Void>() {
        @Override protected Void doInBackground() throws Exception {
          try { MqttTransport.test(settings,secret); return null; }
          finally { Arrays.fill(secret,'\0'); }
        }
        @Override protected void done() {
          try {
            get();
            showStatus("Broker accepted connection; no data published.",true);
          } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            showStatus("Connection test interrupted.",false);
          } catch(ExecutionException ex) {
            showStatus(MqttTransport.describe(ex.getCause()),false);
          } finally {
            setBusy(false);
            refreshExportStatus();
          }
        }
      }.execute();
    }

    private void setBusy(boolean busy) {
      for(JComponent component:inputs) component.setEnabled(!busy);
      if(serviceOwned) interval.setEnabled(false);
      test.setEnabled(!busy);
      details.setEnabled(!busy);
      save.setEnabled(!busy);
      cancel.setEnabled(!busy);
      dialog.setDefaultCloseOperation(busy?WindowConstants.DO_NOTHING_ON_CLOSE:WindowConstants.DISPOSE_ON_CLOSE);
    }

    private void showStatus(String text,boolean success) {
      testStatus.setText((success?"Success: ":"")+text);
      testStatus.setToolTipText(text);

    }

    private static JTextArea statusArea(String initial) {
      JTextArea area=new JTextArea(initial,2,28);
      area.setLineWrap(true);
      area.setWrapStyleWord(true);
      area.setEditable(false);
      area.setOpaque(false);
      area.setFocusable(false);
      area.setFont(UIManager.getFont("Label.font").deriveFont(Font.PLAIN));
      return area;
    }

    private static JTextArea hintArea() {
      JTextArea area=statusArea("");
      area.setColumns(22);
      area.setFont(area.getFont().deriveFont(area.getFont().getSize2D()-1f));
      return area;
    }

    private static JPanel section(String title) {
      JPanel panel=new JPanel(new GridBagLayout());
      panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(title),new EmptyBorder(4,8,6,8)));
      panel.setAlignmentX(Component.LEFT_ALIGNMENT);
      return panel;
    }

    private static void row(JPanel panel,int index,String caption,JComponent field) {
      GridBagConstraints c=new GridBagConstraints();
      c.gridx=0; c.gridy=index; c.anchor=GridBagConstraints.LINE_START; c.insets=new Insets(4,0,4,10);
      JLabel label=new JLabel(caption);
      label.setFont(label.getFont().deriveFont(Font.PLAIN));
      if(field instanceof JTextArea) c.anchor=GridBagConstraints.FIRST_LINE_START;
      label.setLabelFor(field);
      panel.add(label,c);
      c.gridx=1; c.weightx=1; c.fill=GridBagConstraints.HORIZONTAL; c.insets=new Insets(4,0,4,0);
      panel.add(field,c);
    }
  }

}
