package local.proskurnin.preview;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.function.Consumer;

/** Main-thread state for the dialogs owned by one instance of Home. */
final class HomeDialogs<T> {
    private final ArrayList<WeakReference<T>> windows = new ArrayList<>();
    private int generation;

    int generation() { return generation; }

    void track(T dialog) {
        windows.removeIf(ref -> ref.get() == null || ref.get() == dialog);
        windows.add(new WeakReference<>(dialog));
    }

    void close(Consumer<T> dismiss) {
        generation++;
        // Topmost first. Dismiss releases resources without triggering the
        // cancellation handlers that navigate back to the parent menu.
        ArrayList<WeakReference<T>> previous = new ArrayList<>(windows);
        windows.clear();
        for (int i = previous.size() - 1; i >= 0; --i) {
            T window = previous.get(i).get();
            if (window != null) dismiss.accept(window);
        }
    }
}
