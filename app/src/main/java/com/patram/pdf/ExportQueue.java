package com.patram.pdf;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Main-thread export state. Only a queued item can be the save picker's target. */
final class ExportQueue {
    private final List<Workspace.Item> items = new ArrayList<>();
    private Workspace.Item pending;

    Workspace.Item pending() { return pending; }
    int size() { return items.size(); }
    boolean isEmpty() { return items.isEmpty(); }
    List<Workspace.Item> snapshot() { return new ArrayList<>(items); }

    void add(File output, String name) {
        remove(output);
        pending = new Workspace.Item(ExportFile.name("", name), output, output.length(), 1);
        items.add(0, pending);
    }

    void select(Workspace.Item item) {
        if (!items.contains(item)) throw new IllegalArgumentException("Unknown export");
        pending = item;
    }

    void remove(File file) {
        items.removeIf(item -> item.file().equals(file));
        if (pending != null && pending.file().equals(file)) pending = null;
    }

    void clear() {
        items.clear();
        pending = null;
    }

    void save(Workspace workspace) {
        for (Workspace.Item item : items)
            workspace.add("result", item.name(), item.file(), item.size(), 1);
        if (pending != null) workspace.put("pending", pending.file().getName());
    }

    void restore(Workspace workspace) {
        clear();
        for (Workspace.Item item : workspace.read("result", workspace.state.size())) {
            items.add(item);
            if (item.file().getName().equals(workspace.get("pending"))) pending = item;
        }
    }
}
