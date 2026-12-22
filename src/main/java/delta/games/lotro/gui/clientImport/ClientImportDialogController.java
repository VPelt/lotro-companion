package delta.games.lotro.gui.clientImport;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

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
import delta.games.lotro.dat.data.DataFacade;
import delta.games.lotro.integration.mqtt.HomeAssistantMqttExport;
import delta.games.lotro.integration.mqtt.MqttSettingsDialog;
import delta.games.lotro.memory.extraction.MemoryExtractionSession;
import delta.games.lotro.memory.extraction.extractors.MainExtractor;
import delta.games.lotro.memory.extraction.session.ImportConfiguration;
import delta.games.lotro.memory.extraction.session.ImportSession;
import delta.games.lotro.memory.extraction.session.status.ImportStatus;
import delta.games.lotro.memory.extraction.session.status.ImportStatusData;
import delta.games.lotro.memory.extraction.session.status.ImportStatusListener;
import delta.games.lotro.memory.io.MemoryAccess;
import delta.games.lotro.memory.io.LotroProcessesManager;
import delta.games.lotro.memory.io.jna.LotroProcess;
import delta.games.lotro.memory.io.jna.WinInterface;
import delta.games.lotro.utils.dat.DatInterface;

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
  private JLabel _mqttStatus;
  private JButton _mqttSettingsButton;
  private PeriodicImportControls _autoControls;
  private Timer _autoTimer;
  private final PeriodicImportSchedule _schedule=new PeriodicImportSchedule();
  // A previous dialog can be closed while its import worker is still running.
  private static final AtomicBoolean IMPORT_IN_PROGRESS=new AtomicBoolean();
  private VerifiedImport _verified;
  private String _autoMessage="Complete a manual MQTT export first.";
  private boolean _disposed;

  private static final class VerifiedImport
  {
    final LotroProcess process;
    final String processLabel,character,world;
    final HomeAssistantMqttExport.PeriodicTarget target;
    VerifiedImport(LotroProcess process,String character,String world,HomeAssistantMqttExport.PeriodicTarget target)
    {
      this.process=process;
      this.processLabel=String.valueOf(process);
      this.character=character;
      this.world=world;
      this.target=target;
    }
    boolean matchesProcess(LotroProcess candidate)
    {
      return candidate!=null&&process.equals(candidate)&&processLabel.equals(String.valueOf(candidate));
    }
    boolean matchesCharacter(String[] identity)
    {
      return identity!=null&&character.equalsIgnoreCase(identity[0])&&world.equalsIgnoreCase(identity[1]);
    }
    boolean targetStillValid()
    {
      return target.equals(HomeAssistantMqttExport.currentTarget(character,world));
    }
  }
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
        if (!_disposed&&_autoTimer!=null) _autoTimer.start();
      }
      @Override public void componentHidden(ComponentEvent e)
      {
        stopAutomatic("Automatic import stopped.");
        _verified=null;
        if (_autoTimer!=null) _autoTimer.stop();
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
    JButton homeAssistant=GuiFactory.buildButton("Home Assistant…");
    _mqttSettingsButton=homeAssistant; // I18n
    homeAssistant.addActionListener(e -> {
      stopAutomatic("Settings opened; verify again with a manual import.");
      _verified=null;
      MqttSettingsDialog.show(SwingUtilities.getWindowAncestor(panel));
      refreshMqttStatus();
    });
    c=new GridBagConstraints(0,1,1,1,0.0,0.0,GridBagConstraints.WEST,GridBagConstraints.NONE,new Insets(5,5,5,5),0,0);
    panel.add(homeAssistant,c);
    _mqttStatus=new JLabel();
    refreshMqttStatus();
    c.gridx=1;
    c.weightx=1;
    c.fill=GridBagConstraints.HORIZONTAL;
    panel.add(_mqttStatus,c);
    _autoControls=new PeriodicImportControls(e -> toggleAutomatic());
    c=new GridBagConstraints(0,2,2,1,1.0,0.0,GridBagConstraints.WEST,GridBagConstraints.HORIZONTAL,new Insets(5,5,5,5),0,0);
    panel.add(_autoControls,c);
    _autoTimer=new Timer(1000,e -> tickAutomatic());
    return panel;
  }

  private void refreshMqttStatus()
  {
    if (_mqttStatus!=null)
    {
      _mqttStatus.setText(HomeAssistantMqttExport.getSummary());
      _mqttStatus.setToolTipText(HomeAssistantMqttExport.getStatusTooltip());
    }
  }

  private void toggleAutomatic()
  {
    if (_schedule.isArmed())
    {
      stopAutomatic(_schedule.isBusy()?"Stopping after current import.":"Automatic import stopped.");
      return;
    }
    if (_schedule.isBusy()||IMPORT_IN_PROGRESS.get()||_verified==null||
        !_selectionCtrl.isReady()||!_verified.matchesProcess(_selectionCtrl.getSelectedProcess())) return;
    if (!_verified.targetStillValid())
    {
      _verified=null;
      stopAutomatic("MQTT settings changed; run a manual import.");
      return;
    }
    _schedule.arm(_autoControls.minutes(),System.nanoTime());
    lockImportControls();
  }

  private void stopAutomatic(String reason)
  {
    _schedule.stop();
    _autoMessage=reason;
    lockImportControls();
  }

  private void tickAutomatic()
  {
    if (_disposed) return;
    if (_schedule.isArmed()&&!_schedule.isBusy()&&_schedule.secondsUntilNext(System.nanoTime())==0)
    {
      if (_verified==null||!_verified.targetStillValid()||
          !_verified.matchesProcess(_selectionCtrl.getSelectedProcess()))
      {
        _verified=null;
        stopAutomatic("Target changed; run a manual import.");
        return;
      }
      if (_schedule.beginIfDue(System.nanoTime()))
        startWorker(_selectionCtrl.getSelectedProcess(),_verified);
    }
    refreshControls();
  }

  private void refreshControls()
  {
    if (_disposed||_autoControls==null||_selectionCtrl==null) return;
    boolean busy=_schedule.isBusy(),armed=_schedule.isArmed();
    boolean ready=!busy&&!armed&&!IMPORT_IN_PROGRESS.get()&&_verified!=null&&
        _selectionCtrl.isReady()&&_verified.matchesProcess(_selectionCtrl.getSelectedProcess());
    String message=_autoMessage;
    if (busy) message=armed?"Automatic import running…":(_autoMessage.startsWith("Stopping")?"Stopping after current import.":"Import running…");
    else if (armed)
    {
      long seconds=_schedule.secondsUntilNext(System.nanoTime());
      message=String.format(Locale.ROOT,"Next import in %02d:%02d",seconds/60,seconds%60);
    }
    else if (_verified!=null&&!ready) message="Select the verified process again.";
    else if (_verified==null&&message.startsWith("Ready")) message="Complete a manual MQTT export first.";
    _autoControls.update(armed,busy,ready,message,
        "Repeats the selected scope for the verified process; stop or close to prevent further imports.");
    refreshMqttStatus();
  }

  private void lockImportControls()
  {
    if (_disposed||_selectionCtrl==null||_configCtrl==null) return;
    boolean editable=!_schedule.isBusy()&&!_schedule.isArmed();
    _selectionCtrl.setEnabled(editable);
    _configCtrl.setUiState(editable);
    if (_mqttSettingsButton!=null) _mqttSettingsButton.setEnabled(!_schedule.isBusy());
    refreshControls();
  }

  private void doStart()
  {
    if (_disposed||!_selectionCtrl.isReady()||!_schedule.beginManual()) return;
    _verified=null;
    startWorker(_selectionCtrl.getSelectedProcess(),null);
  }

  /** For periodic work, re-use Companion's ordinary process discovery, never another reader. */
  private LotroProcess verifyProcess(DataFacade facade,VerifiedImport expected) throws Exception
  {
    List<LotroProcess> processes=new LotroProcessesManager(facade).fetchDetailedProcesses();
    LotroProcess matched=null;
    if (processes!=null)
    {
      for (LotroProcess process:processes)
      {
        if (expected.matchesProcess(process))
        {
          if (matched!=null) return null;
          matched=process;
        }
      }
    }
    return matched;
  }

  private void startWorker(final LotroProcess selected,final VerifiedImport expected)
  {
    if (selected==null||!IMPORT_IN_PROGRESS.compareAndSet(false,true))
    {
      _schedule.finish(false,System.nanoTime());
      _verified=null;
      stopAutomatic("Another import is active; verify manually.");
      lockImportControls();
      return;
    }
    final ImportConfiguration config;
    final DataFacade facade;
    try
    {
      config=_configCtrl.getConfig();
      facade=DatInterface.getInstance().getFacade();
    }
    catch(Exception ex)
    {
      IMPORT_IN_PROGRESS.set(false);
      _schedule.finish(false,System.nanoTime());
      _verified=null;
      stopAutomatic("Import setup failed; try a manual import.");
      lockImportControls();
      return;
    }
    lockImportControls();
    Thread worker=new Thread(() -> {
      String[] identity=null;
      HomeAssistantMqttExport.Attempt attempt=null;
      String error=null;
      try
      {
        LotroProcess process=selected;
        if (expected!=null)
        {
          if (!expected.targetStillValid()) throw new IllegalStateException("MQTT target changed");
          process=verifyProcess(facade,expected);
          if (process==null)
          {
            error="LOTRO process changed or could not be verified.";
            return;
          }
        }
        final MemoryAccess memoryAccess=buildMemoryAccess(process);
        if (memoryAccess==null)
        {
          error="Cannot connect to the selected LOTRO process.";
          return;
        }
        MemoryExtractionSession session=new MemoryExtractionSession(memoryAccess,facade);
        ImportSession importSession=new ImportSession(config);
        final AtomicReference<String[]> completed=new AtomicReference<String[]>();
        importSession.getStatus().setListener(new ImportStatusListener()
        {
          @Override public void statusUpdate(ImportStatusData data)
          {
            if (data.getImportStatus()==ImportStatus.FINISHED)
              completed.set(new String[]{data.getCharacterName(),data.getServer()});
            else completed.set(null);
            ClientImportDialogController.this.statusUpdate(data);
          }
        });
        MainExtractor extractor=new MainExtractor(session,importSession);
        long startedAt=System.currentTimeMillis();
        extractor.doIt();
        identity=completed.get();
        if (identity==null||identity[0]==null||identity[1]==null)
        {
          error="Import did not complete successfully.";
          return;
        }
        if (expected!=null&&!expected.matchesCharacter(identity))
        {
          error="Character or world changed; no MQTT export sent.";
          return;
        }
        attempt=HomeAssistantMqttExport.afterImport(identity[0],identity[1],startedAt,
            expected!=null?expected.target:null);
      }
      catch(Exception ex)
      {
        error="Import or process verification failed.";
      }
      finally
      {
        final String[] resultIdentity=identity;
        final HomeAssistantMqttExport.Attempt resultAttempt=attempt;
        final String resultError=error;
        IMPORT_IN_PROGRESS.set(false);
        SwingUtilities.invokeLater(() -> finishWorker(selected,expected,resultIdentity,resultAttempt,resultError));
      }
    },"Import worker");
    try { worker.start(); }
    catch(RuntimeException ex)
    {
      IMPORT_IN_PROGRESS.set(false);
      finishWorker(selected,expected,null,null,"Import worker could not start.");
    }
  }

  private void finishWorker(LotroProcess selected,VerifiedImport expected,String[] identity,
                            HomeAssistantMqttExport.Attempt attempt,String error)
  {
    if (_disposed) return;
    boolean success=error==null&&attempt!=null&&attempt.canContinue();
    _schedule.finish(success,System.nanoTime());
    if (expected==null)
    {
      if (success&&attempt.outcome==HomeAssistantMqttExport.Outcome.PUBLISHED&&identity!=null)
      {
        _verified=new VerifiedImport(selected,identity[0],identity[1],attempt.target);
        _autoMessage="Ready — repeats selected import scope.";
      }
      else
      {
        _verified=null;
        _autoMessage=error!=null?error:"Complete a manual MQTT export first.";
      }
    }
    else if (!success||!expected.targetStillValid())
    {
      _verified=null;
      _schedule.stop();
      _autoMessage=error!=null?error:"MQTT export failed or settings changed; verify manually.";
    }
    else if (!_schedule.isArmed())
      _autoMessage="Automatic import stopped.";
    lockImportControls();
  }

  private MemoryAccess buildMemoryAccess(LotroProcess selected)
  {
    WinInterface win=new WinInterface();
    boolean ok=win.start(selected);
    if (!ok)
    {
      return null;
    }
    return win;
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
    // Keep controls locked until both extraction and export have finished.
    refreshControls();
  }

  /**
   * Release all managed resources.
   */
  @Override
  public synchronized void dispose()
  {
    _disposed=true;
    _schedule.stop();
    _verified=null;
    if (_autoTimer!=null)
    {
      _autoTimer.stop();
      _autoTimer=null;
    }
    _autoControls=null;
    _mqttSettingsButton=null;
    _startButton=null;
    _mqttStatus=null;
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
