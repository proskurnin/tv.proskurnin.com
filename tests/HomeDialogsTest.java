package local.proskurnin.preview;

import java.util.ArrayList;
import java.util.Arrays;

public final class HomeDialogsTest {
    private static void require(boolean ok) { if (!ok) throw new AssertionError(); }

    public static void main(String[] args) {
        HomeDialogs<String> dialogs = new HomeDialogs<>();
        HomeDialogs<String> other = new HomeDialogs<>();
        int pending = dialogs.generation();
        dialogs.track("settings");
        dialogs.track("confirmation");
        dialogs.track("confirmation");
        other.track("other");
        ArrayList<String> closed = new ArrayList<>();
        dialogs.close(closed::add);
        require(closed.equals(Arrays.asList("confirmation", "settings")));
        require(pending != dialogs.generation());
        pending = dialogs.generation();
        dialogs.close(closed::add);
        require(closed.size() == 2 && pending != dialogs.generation());
        other.close(closed::add);
        require(closed.get(2).equals("other"));
        dialogs.track("again");
        dialogs.close(name -> dialogs.track("new"));
        dialogs.close(closed::add);
        require(closed.get(3).equals("new"));
        System.out.println("HomeDialogs OK");
    }
}
