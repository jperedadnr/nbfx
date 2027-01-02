/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.nbfx.platform.shell;

import org.netbeans.api.nbfx.actions.KeyMap;
import javafx.event.EventHandler;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import java.util.Locale;
import javafx.application.Platform;
import java.util.WeakHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.collections.ListChangeListener;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.beans.value.WeakChangeListener;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import org.netbeans.api.nbfx.actions.ActionLayerReader;
import org.netbeans.api.nbfx.actions.ActionRef;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.layer.LayerPaths;
import org.netbeans.api.nbfx.views.DynamicMenu;
import org.netbeans.api.nbfx.shell.ShellChromeProfile;
import org.netbeans.api.nbfx.shell.ShellContext;
import org.netbeans.api.nbfx.shell.ShellIconProvider;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Exceptions;

/**
 * Builds a menu bar from the {@code NbFx/Menus} layer and the dynamic sections registered in the
 * same folders. This is the generic builder; it has no IDE-specific menu.
 *
 * @since 1.0
 */
public final class ShellMenuBar {

    private static final Logger LOG = Logger.getLogger(ShellMenuBar.class.getName());

    private static final String DYNAMIC_EXT = LayerPaths.DYNAMIC_SUFFIX.startsWith(".")
            ? LayerPaths.DYNAMIC_SUFFIX.substring(1) : LayerPaths.DYNAMIC_SUFFIX;

    private final ShellContext context;
    private final ShellChromeProfile profile;
    private final Map<FileObject, MenuModel> models = new IdentityHashMap<>();
    private final Map<FileObject, Menu> menus = new IdentityHashMap<>();
    private final MenuBar menuBar;
    /** The items of commands, each to have the keys the key map has for its command. */
    private final Map<MenuItem, Command> keyed = new WeakHashMap<>();
    private final KeyMap keyMap;
    /** Told when the keys of a command are set, as in the options: the items then have them. */
    private final Runnable keysChanged = () -> {
        if (Platform.isFxApplicationThread()) {
            giveKeys();
        } else {
            Platform.runLater(this::giveKeys);
        }
    };

    /** Set on the scene of a bar that is the menu bar of the system, for the keys that one leaves. */
    private final EventHandler<KeyEvent> leftBySystem = this::pressed;

    /** The scene {@link #leftBySystem} is set on, to take it off when the bar is disposed in it. */
    private Scene listened;
    private boolean disposed;

    public ShellMenuBar(ShellContext context) {
        this.context = context;
        this.profile = context.profile();
        this.keyMap = context.lookup().lookup(KeyMap.class);
        this.menuBar = build();
        if (keyMap != null) {
            keyMap.addChangeListener(keysChanged);
        }
    }

    /** The keys of {@code command}: those the user gave it in the key map, none when they were removed there, or else its own. */
    private KeyCombination keysOf(Command command) {
        return keyMap == null ? command.getAccelerator()
                : keyMap.accelerator(command.getId(), command.getAccelerator());
    }

    private void giveKeys() {
        keyed.forEach((item, command) -> item.setAccelerator(keysOf(command)));
    }

    /**
     * Whether the menu bar of macOS takes the keys of {@code event} for its items: it is asked
     * for those with Command or Control, and for the function, arrow and navigation keys. The
     * others - Shift+Enter is one - go to the window alone, and no item has them.
     */
    static boolean takenBySystemMenuBar(KeyEvent event) {
        KeyCode code = event.getCode();
        return event.isShortcutDown() || event.isControlDown() || event.isMetaDown()
                || code.isFunctionKey() || code.isArrowKey() || code.isNavigationKey();
    }

    /**
     * Runs the item whose keys are those of {@code event}, when the menu bar of the system does
     * not take them and nothing in the window did: what the scene does for a menu bar of its own.
     */
    void pressed(KeyEvent event) {
        if (event.isConsumed() || takenBySystemMenuBar(event)) {
            return;
        }
        for (MenuItem item : List.copyOf(keyed.keySet())) {
            KeyCombination keys = item.getAccelerator();
            if (keys != null && keys.match(event) && !item.isDisable()) {
                item.fire();
                event.consume();
                return;
            }
        }
    }

    /**
     * Listens in {@code scene} for the keys the menu bar of the system leaves, and no longer
     * in the one it listened in; {@code null} to listen in none, as once disposed.
     */
    void listenTo(Scene scene) {
        if (listened != null) {
            listened.removeEventHandler(KeyEvent.KEY_PRESSED, leftBySystem);
        }
        listened = disposed ? null : scene;
        if (listened != null) {
            listened.addEventHandler(KeyEvent.KEY_PRESSED, leftBySystem);
        }
    }

    /** The built menu bar. */
    public MenuBar menuBar() {
        return menuBar;
    }

    /** Disposes the dynamic sections created for this bar. */
    public void dispose() {
        if (keyMap != null) {
            keyMap.removeChangeListener(keysChanged);
        }
        keyed.clear();
        // The scene may outlive the bar, as that of a window whose chrome is built again.
        disposed = true;
        listenTo(null);
        for (MenuModel model : models.values()) {
            for (DynamicEntry entry : model.dynamic()) {
                if (entry.content() != null) {
                    entry.content().dispose();
                }
            }
        }
        models.clear();
        menus.clear();
    }

    private MenuBar build() {
        List<Menu> topLevel = new ArrayList<>();
        FileObject root = FileUtil.getConfigFile(LayerPaths.MENUS);
        if (root != null) {
            List<FileObject> folders = new ArrayList<>();
            for (FileObject child : root.getChildren()) {
                if (child.isFolder() && profile.includeMenu(child.getName())) {
                    folders.add(child);
                }
            }
            folders.sort(Comparator
                    .comparingInt((FileObject folder) -> intAttribute(folder, "position", Integer.MAX_VALUE))
                    .thenComparing(FileObject::getName));
            for (FileObject folder : folders) {
                Menu menu = menu(folder);
                if (!menu.getItems().isEmpty()) {
                    topLevel.add(menu);
                }
            }
        }
        MenuBar bar = new MenuBar(topLevel.toArray(Menu[]::new));
        bar.setUseSystemMenuBar(profile.useSystemMenuBar());
        if (profile.useSystemMenuBar()
                && System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) {
            bar.sceneProperty().addListener((obs, was, now) -> listenTo(now));
        }
        return bar;
    }

    /** The stable menu instance for {@code folder}, built once and refilled as sections change. */
    private Menu menu(FileObject folder) {
        Menu existing = menus.get(folder);
        if (existing != null) {
            return existing;
        }
        String title = stringAttribute(folder, "displayName", folder.getName());
        Menu menu = new Menu(title);
        menu.setId(folder.getName());
        menus.put(folder, menu);
        MenuModel model = model(folder, menu);
        fill(menu, model);
        return menu;
    }

    /**
     * Fills {@code menu} from {@code model}. Each entry keeps its rendered items, so a dynamic
     * update can replace only its own range; separators are laid out in one pass over the whole
     * entry list, so a section becoming empty or non-empty cannot leave a stale separator.
     */
    private void fill(Menu menu, MenuModel model) {
        for (EntryState state : model.states()) {
            state.rendered = render(state.entry());
        }
        layout(menu, model);
    }

    /** Adds the rendered entries and their separators in model order, reusing the item instances. */
    private void layout(Menu menu, MenuModel model) {
        menu.getItems().clear();
        for (EntryState state : model.states()) {
            List<MenuItem> content = state.rendered;
            if (content.isEmpty()) {
                continue;
            }
            if (state.entry().separatorBefore() && !menu.getItems().isEmpty()
                    && !(menu.getItems().get(menu.getItems().size() - 1) instanceof SeparatorMenuItem)) {
                menu.getItems().add(new SeparatorMenuItem());
            }
            menu.getItems().addAll(content);
        }
    }

    /** Replaces the items owned by {@code entry}, then normalises the whole menu's separators. */
    private void refreshDynamic(Menu menu, MenuModel model, DynamicEntry entry) {
        for (EntryState state : model.states()) {
            if (state.entry() == entry) {
                state.rendered = render(entry);
                layout(menu, model);
                return;
            }
        }
    }

    /** The items an entry contributes; empty when a command is missing or a section is empty. */
    private List<MenuItem> render(Entry entry) {
        if (entry instanceof StaticEntry staticEntry) {
            return staticEntry.item() == null ? List.of() : List.of(staticEntry.item());
        }
        if (entry instanceof DynamicEntry dynamic) {
            if (dynamic.submenu() != null) {
                return dynamic.submenu().getItems().isEmpty() ? List.of() : List.of(dynamic.submenu());
            }
            return dynamic.content() == null ? List.of() : List.copyOf(dynamic.content().items());
        }
        if (entry instanceof SubmenuEntry submenu) {
            Menu child = menu(submenu.folder());
            return child.getItems().isEmpty() ? List.of() : List.of(child);
        }
        return List.of();
    }

    private MenuModel model(FileObject folder, Menu owner) {
        List<Entry> entries = new ArrayList<>();
        for (ActionRef ref : ActionLayerReader.readForProfile(folder, profile.id())) {
            if (!profile.includeMenuItem(folder.getName(), ref.actionId())) {
                continue;
            }
            entries.add(new StaticEntry(ref.position(), ref.actionId(), ref.separatorBefore(),
                    menuItem(ref.actionId())));
        }
        List<DynamicEntry> dynamicEntries = readDynamic(folder, owner);
        entries.addAll(dynamicEntries);
        for (FileObject child : folder.getChildren()) {
            if (child.isFolder() && profile.includeMenu(child.getName())) {
                entries.add(new SubmenuEntry(
                        intAttribute(child, "position", Integer.MAX_VALUE),
                        child.getName(),
                        Boolean.TRUE.equals(child.getAttribute("separatorBefore")),
                        child));
            }
        }
        entries.sort(Comparator.comparingInt(Entry::position).thenComparing(Entry::id));
        List<EntryState> states = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            states.add(new EntryState(entry));
        }
        MenuModel model = new MenuModel(List.copyOf(states), List.copyOf(dynamicEntries));
        models.put(folder, model);
        return model;
    }

    private List<DynamicEntry> readDynamic(FileObject folder, Menu owner) {
        List<DynamicEntry> entries = new ArrayList<>();
        for (FileObject child : folder.getChildren()) {
            if (!child.isData() || !child.hasExt(DYNAMIC_EXT)) {
                continue;
            }
            if (!profile.includeMenuItem(folder.getName(), child.getName())) {
                continue;
            }
            String factoryName = stringAttribute(child, "factory", "");
            if (factoryName.isEmpty()) {
                continue;
            }
            int position = intAttribute(child, "position", Integer.MAX_VALUE);
            boolean separatorBefore = Boolean.TRUE.equals(child.getAttribute("separatorBefore"));
            String displayName = stringAttribute(child, "displayName", "");
            DynamicMenu content = createDynamic(factoryName, child);
            Menu submenu = null;
            if (content != null && !displayName.isEmpty()) {
                submenu = new Menu(displayName);
                submenu.setId(child.getName());
                submenu.getItems().setAll(content.items());
                Menu dynamicSubmenu = submenu;
                content.items().addListener((ListChangeListener<MenuItem>) change ->
                        dynamicSubmenu.getItems().setAll(content.items()));
            }
            DynamicEntry entry = new DynamicEntry(position, child.getName(), separatorBefore,
                    content, submenu);
            if (content != null) {
                content.items().addListener((ListChangeListener<MenuItem>) change -> {
                    MenuModel current = models.get(folder);
                    if (current != null) {
                        refreshDynamic(owner, current, entry);
                    }
                });
            }
            entries.add(entry);
        }
        return entries;
    }

    private DynamicMenu createDynamic(String factoryName, FileObject entry) {
        for (DynamicMenu.Factory factory : context.lookup().lookupAll(DynamicMenu.Factory.class)) {
            if (factory.factoryId().equals(factoryName)) {
                try {
                    return factory.create(context.lookup());
                } catch (RuntimeException ex) {
                    Exceptions.printStackTrace(ex);
                    return null;
                }
            }
        }
        // Said in a line: what is missing is a registration, and where this was called from says
        // nothing about it - a menu is read for each menu bar, in every window.
        LOG.log(Level.WARNING, "No DynamicMenu.Factory registered for {0}, which {1} asks for",
                new Object[] {factoryName, entry.getPath()});
        return null;
    }

    private MenuItem menuItem(String commandId) {
        Command command = context.command(commandId);
        if (command == null) {
            return null;
        }
        // A command that toggles is a check item, which says whether it is on.
        ObservableValue<Boolean> selected = command.selectedProperty();
        MenuItem item = selected == null ? new MenuItem(command.getText()) : checkItem(command, selected);
        item.setGraphic(context.icon(command, ShellIconProvider.MENU_SIZE));
        item.disableProperty().bind(command.disabledProperty());
        if (selected == null) {
            item.setOnAction(event -> command.run());
        }
        // The keys the user set in the options, and not those of the command alone.
        item.setAccelerator(keysOf(command));
        keyed.put(item, command);
        return item;
    }

    /**
     * A check item for a command that toggles: checked while the command says it is on. Chosen,
     * it runs the command, and shows what the command says then, not what the click made of it.
     */
    private static MenuItem checkItem(Command command, ObservableValue<Boolean> selected) {
        CheckMenuItem item = new CheckMenuItem(command.getText());
        item.setSelected(Boolean.TRUE.equals(selected.getValue()));
        // Held by the item, and weakly by the command: an item that is let go of is not kept
        // by a command that outlives it.
        ChangeListener<Boolean> follow = (value, was, now) -> item.setSelected(Boolean.TRUE.equals(now));
        item.getProperties().put(ChangeListener.class, follow);
        selected.addListener(new WeakChangeListener<>(follow));
        item.setOnAction(event -> {
            command.run();
            item.setSelected(Boolean.TRUE.equals(selected.getValue()));
        });
        return item;
    }

    private static int intAttribute(FileObject file, String name, int fallback) {
        return file.getAttribute(name) instanceof Integer value ? value : fallback;
    }

    private static String stringAttribute(FileObject file, String name, String fallback) {
        return file.getAttribute(name) instanceof String value && !value.isBlank() ? value : fallback;
    }

    private record MenuModel(List<EntryState> states, List<DynamicEntry> dynamic) {
    }

    private static final class EntryState {
        private final Entry entry;
        private List<MenuItem> rendered = List.of();

        EntryState(Entry entry) {
            this.entry = entry;
        }

        Entry entry() {
            return entry;
        }
    }

    private sealed interface Entry permits StaticEntry, DynamicEntry, SubmenuEntry {
        int position();
        String id();
        boolean separatorBefore();
    }

    private record StaticEntry(int position, String commandId, boolean separatorBefore,
            MenuItem item) implements Entry {
        @Override
        public String id() {
            return commandId;
        }
    }

    private record DynamicEntry(int position, String id, boolean separatorBefore,
            DynamicMenu content, Menu submenu) implements Entry {
    }

    private record SubmenuEntry(int position, String id, boolean separatorBefore, FileObject folder)
            implements Entry {
    }
}
