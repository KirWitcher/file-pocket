package dev.kiril.files;

import java.util.*;

/** Selection order preserves the first item when select-all is toggled off. */
public final class SelectionSet<T> extends LinkedHashSet<T> {
    public void toggleAll(Collection<T> visible) {
        if (visible.isEmpty()) return;
        T first = isEmpty() ? visible.iterator().next() : iterator().next();
        if (containsAll(visible)) { clear(); add(first); }
        else addAll(visible);
    }
}
