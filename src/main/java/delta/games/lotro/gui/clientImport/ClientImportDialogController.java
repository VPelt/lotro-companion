package delta.games.lotro.gui.clientImport;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import delta.common.ui.swing.GuiFactory;
import delta.common.ui.swing.windows.DefaultDialogController;
import delta.common.ui.swing.windows.WindowController;
import delta.games.lotro.integration.mqtt.MqttSettingsDialog;
import delta.games.lotro.memory.extraction.session.ImportConfiguration;
import delta.games.lotro.memory.extraction.session.status.ImportStatusData;
import delta.games.lotro.memory.extraction.session.status.ImportStatusListener;

/**
 * Basic dialog to control the client import.
 * @author DAM
 */
public class ClientImportDialogController extends DefaultDialogController implements ImportStatusListener
{
  /**
   * Identifier of this dialog.
   */
  public static final String IDENTIFIER="CLIENT_IMPORT";
  // UI
  // - start button
  private JButton _startButton;
  private JLabel _importStatus;
  private Timer _busyTimer;
  private boolean _manualBusy;
  private boolean _disposed;
  // - controllers
  private ImportCharacterSelectionController _selectionCtrl;
  private ImportConfigurationPanelController _configCtrl;
  private ClientImportHowToPanelController _howToCtrl;
  private ImportResultDisplayController _displayCtrl;

  /**
   * Constructor.
   * @param parent Parent window controller.
   */
  public ClientImportDialogController(WindowController parent)
  {
    super(parent);
  }

  @Override
  protected JDialog build()
  {
    JDialog dialog=super.build();
    dialog.setModal(false);
    dialog.setTitle("Import from local client"); // I18n
    dialog.setResizable(false);
    dialog.addComponentListener(new ComponentAdapter()
    {
      @Override public void componentShown(ComponentEvent e)
      {
        if (!_disposed&&_busyTimer!=null) { refreshControls(); _busyTimer.start(); }
      }
      @Override public void componentHidden(ComponentEvent e)
      {
        if (_busyTimer!=null) _busyTimer.stop();
      }
    });
    dialog.pack();
    WindowController controller=getParentController();
    if (controller!=null)
    {
      Window parentWindow=controller.getWindow();
      dialog.setLocationRelativeTo(parentWindow);
    }
    return dialog;
  }

  /**
   * Get the window identifier for a given toon.
   * @return A window identifier.
   */
  public static String getIdentifier()
  {
    return IDENTIFIER;
  }

  @Override
  public String getWindowIdentifier()
  {
    return getIdentifier();
  }

  @Override
  protected JComponent buildContents()
  {
    JPanel ret=GuiFactory.buildBackgroundPanel(new GridBagLayout());
    // How-to panel
    _howToCtrl=new ClientImportHowToPanelController();
    JComponent howTo=_howToCtrl.getHowToGadget();
    howTo.setBorder(GuiFactory.buildTitledBorder("How To?")); // I18n
    GridBagConstraints c=new GridBagConstraints(0,0,2,1,1.0,1.0,GridBagConstraints.NORTHWEST,GridBagConstraints.HORIZONTAL,new Insets(0,0,0,0),0,0);
    ret.add(howTo,c);
    // Configuration panel
    _configCtrl=new ImportConfigurationPanelController();
    JPanel configurationPanel=_configCtrl.getPanel();
    configurationPanel.setBorder(GuiFactory.buildTitledBorder("Configuration")); // I18n
    c=new GridBagConstraints(0,1,1,2,0.0,0.0,GridBagConstraints.NORTHWEST,GridBagConstraints.NONE,new Insets(0,0,0,0),0,0);
    ret.add(configurationPanel,c);
    // Commands panel
    JPanel commandPanel=buildCommandsPanel();
    c=new GridBagConstraints(1,1,1,1,0.0,0.0,GridBagConstraints.NORTHWEST,GridBagConstraints.NONE,new Insets(0,0,0,0),0,0);
    ret.add(commandPanel,c);
    // Display panel
    _displayCtrl=new ImportResultDisplayController();
    JPanel displayPanel=_displayCtrl.getPanel();
    displayPanel.setBorder(GuiFactory.buildTitledBorder("Results")); // I18n
    c=new GridBagConstraints(1,2,1,0,1.0,1.0,GridBagConstraints.WEST,GridBagConstraints.NONE,new Insets(0,0,0,0),0,0);
    ret.add(displayPanel,c);
    return ret;
  }

  private JPanel buildCommandsPanel()
  {
    // Start button
    _startButton=GuiFactory.buildButton("Start"); // I18n
    ActionListener alStart=new ActionListener()
    {
      @Override
      public void actionPerformed(ActionEvent e)
      {
        doStart();
      }
    };
    _startButton.addActionListener(alStart);

    // Select LOTRO process combo-box
    _selectionCtrl=new ImportCharacterSelectionController(_startButton);

    JPanel panel=GuiFactory.buildPanel(new GridBagLayout());
    GridBagConstraints c=new GridBagConstraints(0,0,1,1,0.0,0.0,GridBagConstraints.WEST,GridBagConstraints.NONE,new Insets(5,5,5,5),0,0);
    panel.add(_startButton,c);
    c.gridx++;
    c.weightx=1;
    c.fill=GridBagConstraints.HORIZONTAL;
    JPanel selectionPanel=_selectionCtrl.getPanel();
    panel.add(selectionPanel,c);
    JButton homeAssistant=GuiFactory.buildButton("MQTT settings…");
    homeAssistant.addActionListener(e -> MqttSettingsDialog.show(SwingUtilities.getWindowAncestor(panel)));
    c=new GridBagConstraints(0,1,1,1,0.0,0.0,GridBagConstraints.WEST,GridBagConstraints.NONE,new Insets(5,5,5,5),0,0);
    panel.add(homeAssistant,c);
    _importStatus=new JLabel(" ");
    c.gridx=1;
    c.weightx=1;
    c.fill=GridBagConstraints.HORIZONTAL;
    panel.add(_importStatus,c);
    _busyTimer=new Timer(500,e -> refreshControls());
    return panel;
  }

  private void refreshControls()
  {
    if (_disposed||_selectionCtrl==null||_configCtrl==null) return;
    boolean busy=_manualBusy||ClientImportRunner.isBusy();
    _selectionCtrl.setEnabled(!busy);
    _configCtrl.setUiState(!busy);
    if (_manualBusy) _importStatus.setText("Manual import running…");
    else if (busy) _importStatus.setText("Waiting for another import…");
    else if (_importStatus.getText().startsWith("Waiting")) _importStatus.setText(" ");
  }

  private void doStart()
  {
    if (_disposed||_manualBusy||!_selectionCtrl.isReady()||ClientImportRunner.isBusy()) return;
    final ImportConfiguration config;
    try { config=_configCtrl.getConfig(); }
    catch(RuntimeException ex) { _importStatus.setText("Import setup failed."); return; }
    _manualBusy=true;
    boolean started=ClientImportRunner.start(_selectionCtrl.getSelectedProcess(),config,
        this,delta.games.lotro.integration.mqtt.HomeAssistantMqttExport.manualForwarder(),(result,forwarded)-> {
      if (_disposed) return;
      _manualBusy=false;
      _importStatus.setText(result.succeeded()?"Import complete.":result.error);
      refreshControls();
    });
    if (!started)
    {
      _manualBusy=false;
      _importStatus.setText("Another import is active; try again.");
    }
    refreshControls();
  }

  @Override
  public void statusUpdate(final ImportStatusData data)
  {
    Runnable r=new Runnable()
    {
      @Override
      public void run()
      {
        updateUi(data);
      }
    };
    SwingUtilities.invokeLater(r);
  }

  private synchronized void updateUi(ImportStatusData data)
  {
    // If disposed, return immediately
    if (_startButton==null)
    {
      return;
    }
    // Update results display
    _displayCtrl.updateUi(data);
    // Keep controls locked until the shared worker has finished.
    refreshControls();
  }

  /**
   * Release all managed resources.
   */
  @Override
  public synchronized void dispose()
  {
    _disposed=true;
    if (_busyTimer!=null)
    {
      _busyTimer.stop();
      _busyTimer=null;
    }
    _startButton=null;
    _importStatus=null;
    if (_displayCtrl!=null)
    {
      _displayCtrl.dispose();
      _displayCtrl=null;
    }
    if (_howToCtrl!=null)
    {
      _howToCtrl.dispose();
      _howToCtrl=null;
    }
    if (_configCtrl!=null)
    {
      _configCtrl.dispose();
      _configCtrl=null;
    }
    if (_selectionCtrl!=null)
    {
      _selectionCtrl.dispose();
      _selectionCtrl=null;
    }
    super.dispose();
  }
}

