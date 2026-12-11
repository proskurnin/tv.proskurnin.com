package local.proskurnin.preview;

final class TaskFocus {
    static int initial(boolean fromHome, String source, String first, int count) {
        return !fromHome && count > 1 && source != null && source.equals(first) ? 1 : 0;
    }
}
