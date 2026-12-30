package delta.games.lotro.integration.mqtt;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import delta.games.lotro.extractors.evidence.NormalImportDecodedObserver;
import delta.games.lotro.extractors.evidence.NormalImportDecodedObserver.Event;
import delta.games.lotro.extractors.evidence.NormalImportDecodedObserver.Group;
import delta.games.lotro.extractors.evidence.NormalImportDecodedObserver.Scope;
import delta.games.lotro.extractors.evidence.NormalImportDecodedObserver.StorageEvent;

/** Offline synthetic observer lifecycle; no game access or production data. */
public final class NativeObserverGroupIsolationSelfTest {
  private static void require(boolean valid,String message) {
    if(!valid) throw new AssertionError(message);
  }
  private static Event row(Group group) throws Exception {
    Constructor<StorageEvent> ctor=StorageEvent.class.getDeclaredConstructor(Group.class,int.class,
        Integer.class,Integer.class,Integer.class,String.class,Long.class,boolean.class,Integer.class);
    ctor.setAccessible(true);
    return ctor.newInstance(group,1,1,null,null,null,null,true,1);
  }
  private static void add(Scope scope,Event row) throws Exception {
    Method method=Scope.class.getDeclaredMethod("add",Event.class);
    method.setAccessible(true);
    method.invoke(scope,row);
  }
  private static void groups(Scope s,Group... expected) {
    List<Event> rows=s.observations();
    require(rows.size()==expected.length,"unexpected row count: "+rows.size());
    for(int i=0;i<expected.length;i++)
      require(rows.get(i).group==expected[i],"unexpected group "+rows.get(i).group);
  }
  public static void main(String[] args) throws Exception {
    // An actual malformed descriptor callback previously cleared all observations.
    try(Scope s=NormalImportDecodedObserver.begin()) {
      s.activeGroup(Group.BAGS); add(s,row(Group.BAGS));
      s.activeGroup(Group.OWN_VAULT); add(s,row(Group.OWN_VAULT));
      NormalImportDecodedObserver.vaultSkipped(null);
      groups(s,Group.BAGS);
      add(s,row(Group.OWN_VAULT)); // rejected group cannot revive
      s.activeGroup(Group.SHARED_VAULT); add(s,row(Group.SHARED_VAULT));
      groups(s,Group.BAGS,Group.SHARED_VAULT);
    }
    // A group exceeding the unchanged 8192-event aggregate cap loses its
    // own partial rows and frees space for following groups.
    try(Scope s=NormalImportDecodedObserver.begin()) {
      s.activeGroup(Group.BAGS); add(s,row(Group.BAGS));
      s.activeGroup(Group.QUESTS);
      Event repeated=row(Group.QUESTS);
      for(int i=0;i<8192;i++) add(s,repeated);
      groups(s,Group.BAGS);
      s.activeGroup(Group.DEEDS); add(s,row(Group.DEEDS));
      groups(s,Group.BAGS,Group.DEEDS);
    }
    // Two separate starts of a group are ambiguous, not one coherent capture.
    try(Scope s=NormalImportDecodedObserver.begin()) {
      s.activeGroup(Group.BAGS); add(s,row(Group.BAGS));
      s.activeGroup(Group.QUESTS); add(s,row(Group.QUESTS));
      s.activeGroup(Group.BAGS); add(s,row(Group.BAGS));
      groups(s,Group.QUESTS);
      s.invalidate(); // a global identity/status failure still invalidates all
      groups(s);
    }
    System.out.println("Native observer group isolation: 3 scenarios passed.");
  }
}
