package delta.games.lotro.gui.clientImport;

import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.List;
import java.util.Collections;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import delta.common.ui.swing.GuiFactory;
import delta.common.ui.swing.combobox.ComboBoxController;
import delta.common.ui.swing.combobox.ItemSelectionListener;
import delta.common.ui.swing.panels.AbstractPanelController;
import delta.games.lotro.dat.data.DataFacade;
import delta.games.lotro.gui.utils.l10n.Labels;
import delta.games.lotro.memory.io.LotroProcessesManager;
import delta.games.lotro.memory.io.jna.LotroProcess;
import delta.games.lotro.utils.dat.DatInterface;

/**
 * Controller for the character selection panel:
 * <ul>
 * <li>LotRO process selection combo-box,
 * <li>Refresh button + associated thread,
 * <li>a reference to the Start button in the parent controller.
 * </ul>
 * @author DAM
 */
public class ImportCharacterSelectionController extends AbstractPanelController
{
  // UI
  // - Start button
  private JButton _startButton;
  // - Refresh button
  private JButton _refreshButton;
  // - Processes combo box
  private ComboBoxController<LotroProcess> _processComboBoxCtrl;
  // Services
  private LotroProcessesManager _processesMgr;
  // Refresh management
  private boolean _enabled=true;
  private boolean _refreshing;
  private boolean _disposed;

  /**
   * Constructor.
   * @param startButton Managed 'start' button.
   */
  public ImportCharacterSelectionController(JButton startButton)
  {
    _startButton=startButton;
    DatInterface datInterface=DatInterface.getInstance();
    DataFacade dataFacade=datInterface.getFacade();
    _processesMgr=new LotroProcessesManager(dataFacade);
    setPanel(buildPanel());
    refresh();
  }

  private JPanel buildPanel()
  {
    // Refresh button
    _refreshButton=GuiFactory.buildButton("Refresh");
    ActionListener al=new ActionListener()
    {
      @Override
      public void actionPerformed(ActionEvent e)
      {
        refresh();
      }
    };
    _refreshButton.addActionListener(al);
    // Process chooser
    _processComboBoxCtrl=new ComboBoxController<LotroProcess>();
    _processComboBoxCtrl.addListener(new ItemSelectionListener<LotroProcess>()
    {
      @Override
      public void itemSelected(LotroProcess process)
      {
        refreshControls();
      }
    });

    JPanel ret=GuiFactory.buildPanel(new FlowLayout());
    ret.add(_processComboBoxCtrl.getComboBox());
    ret.add(_refreshButton);
    return ret;
  }

  /**
   * Update the list of LOTRO processes currently running
   * @param processes Updated list of LOTRO processes
   */
  private void updateProcessComboBox(List<LotroProcess> processes)
  {
    if (processes.isEmpty())
    {
      _processComboBoxCtrl.removeAllItems();
      _processComboBoxCtrl.addEmptyItem(Labels.getLabel("clientimport.processeslist.notfound"));
      _processComboBoxCtrl.selectItem(null);
    }
    else
    {
      LotroProcess oldSelected = _processComboBoxCtrl.getSelectedItem(); // NPE!
      _processComboBoxCtrl.removeAllItems();
      _processComboBoxCtrl.addItems(processes);
      _processComboBoxCtrl.selectItem(oldSelected);
      if (_processComboBoxCtrl.getSelectedItem()==null)
      {
        _processComboBoxCtrl.selectItem(_processComboBoxCtrl.getItems().get(0));
      }
    }
    refreshControls();
  }

  /**
   * Get the selected process.
   * @return A process (may be <code>null</code>).
   */
  public LotroProcess getSelectedProcess()
  {
    return _processComboBoxCtrl!=null?_processComboBoxCtrl.getSelectedItem():null;
  }

  /** True only when the process list is stable and enabled for manual import. */
  public boolean isReady()
  {
    return _enabled&&!_refreshing&&!_disposed&&getSelectedProcess()!=null;
  }

  private void refresh()
  {
    if (_refreshing||!_enabled||_disposed) return;
    _refreshing=true;
    refreshControls();
    final LotroProcessesManager manager=_processesMgr;
    Thread thread=new Thread(() -> {
      List<LotroProcess> result;
      try
      {
        result=manager.fetchDetailedProcesses();
      }
      catch(Exception e)
      {
        result=Collections.emptyList();
      }
      final List<LotroProcess> processes=result!=null?result:Collections.emptyList();
      SwingUtilities.invokeLater(() -> {
        if (_disposed) return;
        updateProcessComboBox(processes);
        _refreshing=false;
        refreshControls();
      });
    },"Process selector update thread");
    thread.setDaemon(true);
    thread.start();
  }

  /** Preserve the parent lock even if a refresh or selection event arrives. */
  public void setEnabled(boolean enabled)
  {
    _enabled=enabled;
    refreshControls();
  }

  private void refreshControls()
  {
    boolean enabled=_enabled&&!_refreshing&&!_disposed;
    if (_refreshButton!=null) _refreshButton.setEnabled(enabled);
    if (_processComboBoxCtrl!=null) _processComboBoxCtrl.getComboBox().setEnabled(enabled);
    if (_startButton!=null) _startButton.setEnabled(isReady());
  }

  @Override
  public void dispose()
  {
    _disposed=true;
    super.dispose();
    _processesMgr=null;
    // Controllers
    if (_processComboBoxCtrl!=null)
    {
      _processComboBoxCtrl.dispose();
      _processComboBoxCtrl=null;
    }
    // UI
    _startButton=null;
    _refreshButton=null;

  }
}
