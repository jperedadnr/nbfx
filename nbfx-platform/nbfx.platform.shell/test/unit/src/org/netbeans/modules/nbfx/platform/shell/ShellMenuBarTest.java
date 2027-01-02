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

import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import org.netbeans.api.nbfx.shell.ShellChromeProfile;
import org.netbeans.api.nbfx.shell.ShellContext;
import org.netbeans.api.nbfx.shell.ShellCommandResolver;
import org.netbeans.api.nbfx.shell.ShellProfileSpec;
import org.netbeans.api.nbfx.shell.WindowKind;
import org.netbeans.api.nbfx.views.DynamicMenu;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import org.junit.Test;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.RunnableCommand;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The generic menu builder: static references and dynamic sections merge by position, a dynamic
 * section follows its items, a submenu containing only a dynamic section is still shown, and the
 * section is disposed with the bar.
 */
public class ShellMenuBarTest {

    @Test
    public void dynamicSectionsMergeAndFollowTheirItems() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject root = configRoot();
            FileObject folder = createFolder(root, "NbFx/Menus/TestMenu");
            FileObject sub = createFolder(folder, "OnlyDynamic");
            try {
                createRef(folder, "static.ref", "test.static", 10);
                createDynamic(folder, "section.dynamic", TestFactory.class.getName(), 20);
                createDynamic(sub, "section.dynamic", SubFactory.class.getName(), 10);

                TestFactory factory = new TestFactory();
                ShellContext context = new ShellContext(new org.openide.util.lookup.ProxyLookup(
                        Lookups.fixed(factory, new SubFactory(), resolver()), Lookup.getDefault()));
                ShellMenuBar bar = new ShellMenuBar(context);
                try {
                    Menu menu = menu(bar, "TestMenu");
                    assertNotNull("the test menu was not built", menu);
                    assertEquals(List.of("Static", "Dynamic", "OnlyDynamic"), texts(menu));
                    Menu onlyDynamic = menuContaining(menu, "OnlyDynamic");
                    assertNotNull("the dynamic-only submenu was not built", onlyDynamic);
                    assertEquals(List.of("Sub"), texts(onlyDynamic));

                    factory.items.add(new MenuItem("More"));
                    assertEquals(List.of("Static", "Dynamic", "More", "OnlyDynamic"), texts(menu));
                } finally {
                    bar.dispose();
                }
                assertTrue("the dynamic section was not disposed", factory.disposed);
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }


    @Test
    public void dynamicSectionUpdatesOnlyItsOwnRange() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject root = configRoot();
            FileObject folder = createFolder(root, "NbFx/Menus/RefreshMenu");
            try {
                createRef(folder, "static.ref", "test.static", 10);
                createDynamic(folder, "section.dynamic", TestFactory.class.getName(), 20);
                TestFactory factory = new TestFactory("Dynamic");
                ShellMenuBar bar = new ShellMenuBar(new ShellContext(new org.openide.util.lookup.ProxyLookup(
                        Lookups.fixed(factory, resolver()), Lookup.getDefault())));
                try {
                    Menu menu = menu(bar, "RefreshMenu");
                    MenuItem staticItem = menu.getItems().get(0);
                    factory.items.add(new MenuItem("More"));
                    assertEquals(List.of("Static", "Dynamic", "More"), texts(menu));
                    assertSame("the static item was recreated", staticItem, menu.getItems().get(0));
                } finally {
                    bar.dispose();
                }
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }

    @Test
    public void dynamicSectionSeparatorFollowsEmptiness() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject root = configRoot();
            FileObject folder = createFolder(root, "NbFx/Menus/SeparatorMenu");
            try {
                createRef(folder, "first.ref", "test.static", 10);
                FileObject dynamic = createData(folder, "section.dynamic");
                set(dynamic, "factory", TestFactory.class.getName());
                set(dynamic, "position", 20);
                set(dynamic, "separatorBefore", true);
                createRef(folder, "last.ref", "test.static", 30);

                TestFactory factory = new TestFactory("Dynamic");
                ShellMenuBar bar = new ShellMenuBar(new ShellContext(new org.openide.util.lookup.ProxyLookup(
                        Lookups.fixed(factory, resolver()), Lookup.getDefault())));
                try {
                    Menu menu = menu(bar, "SeparatorMenu");
                    assertEquals(List.of("Static", "---", "Dynamic", "Static"),
                            itemDescriptions(menu));

                    factory.items.clear();
                    assertEquals("an emptied section must not leave its separator",
                            List.of("Static", "Static"), itemDescriptions(menu));

                    factory.items.add(new MenuItem("More"));
                    assertEquals("a refilled section gets its separator back",
                            List.of("Static", "---", "More", "Static"), itemDescriptions(menu));
                } finally {
                    bar.dispose();
                }
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }

    @Test
    public void submenusMergeByPositionAndSeparator() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject root = configRoot();
            FileObject folder = createFolder(root, "NbFx/Menus/PositionMenu");
            FileObject early = createFolder(folder, "EarlySub");
            FileObject late = createFolder(folder, "LateSub");
            try {
                set(early, "position", 5);
                createRef(early, "sub.ref", "test.static", 10);
                set(late, "position", 200);
                set(late, "separatorBefore", true);
                createRef(late, "sub.ref", "test.static", 10);
                createRef(folder, "first.ref", "test.static", 10);
                createRef(folder, "last.ref", "test.static", 300);

                // The default lookup supplies the factories of the dynamic menus the real layers declare.
                ShellMenuBar bar = new ShellMenuBar(new ShellContext(new org.openide.util.lookup.ProxyLookup(
                        Lookups.fixed(resolver()), Lookup.getDefault())));
                try {
                    Menu menu = menu(bar, "PositionMenu");
                    assertNotNull("the test menu was not built", menu);
                    assertEquals(List.of("EarlySub", "Static", "---", "LateSub", "Static"),
                            itemDescriptions(menu));
                } finally {
                    bar.dispose();
                }
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }

    @Test
    public void dynamicDisplayNameBuildsASubmenu() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject root = configRoot();
            FileObject folder = createFolder(root, "NbFx/Menus/SubmenuMenu");
            try {
                createDynamic(folder, "recent.dynamic", TestFactory.class.getName(), 10, "Recent");
                TestFactory factory = new TestFactory("Dynamic");
                ShellMenuBar bar = new ShellMenuBar(new ShellContext(new org.openide.util.lookup.ProxyLookup(
                        Lookups.fixed(factory, resolver()), Lookup.getDefault())));
                try {
                    Menu menu = menu(bar, "SubmenuMenu");
                    Menu submenu = (Menu) menu.getItems().get(0);
                    assertEquals("Recent", submenu.getText());
                    assertEquals(List.of("Dynamic"), texts(submenu));
                    factory.items.clear();
                    assertTrue("an empty dynamic submenu must not be shown", menu.getItems().isEmpty());
                } finally {
                    bar.dispose();
                }
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }

    @Test
    public void profileFiltersMenuItems() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject root = configRoot();
            FileObject folder = createFolder(root, "NbFx/Menus/ProfileMenu");
            try {
                createRef(folder, "static.ref", "test.static", 10);
                createDynamic(folder, "section.dynamic", TestFactory.class.getName(), 20);
                ShellChromeProfile profile = new ShellChromeProfile() {
                    @Override
                    public boolean includeMenu(String menuId) {
                        return true;
                    }

                    @Override
                    public boolean includeMenuItem(String menuId, String itemId) {
                        return !"test.static".equals(itemId);
                    }

                    @Override
                    public boolean includeToolBar(String toolBarId) {
                        return true;
                    }
                };
                TestFactory factory = new TestFactory();
                ShellMenuBar bar = new ShellMenuBar(new ShellContext(new org.openide.util.lookup.ProxyLookup(
                        Lookups.fixed(factory, resolver(), profile), Lookup.getDefault())));
                try {
                    Menu menu = menu(bar, "ProfileMenu");
                    assertEquals(List.of("Dynamic"), texts(menu));
                } finally {
                    bar.dispose();
                }
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }

    @Test
    public void actionReferenceProfilesFilterMenuEntries() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject folder = createFolder(configRoot(), "NbFx/Menus/ActionProfileMenu");
            try {
                createRef(folder, "any.ref", "test.static", 10);
                createRef(folder, "main.ref", "test.static", 20);
                FileObject other = createData(folder, "other.ref");
                set(other, "actionId", "test.static");
                set(other, "position", 30);
                set(other, "profiles", "presentation");
                ShellProfileSpec profile = new ShellProfileSpec("main", WindowKind.MAIN,
                        Set.of(), null, true);
                ShellMenuBar bar = new ShellMenuBar(new ShellContext(
                        Lookups.fixed(resolver(), profile)));
                try {
                    assertEquals(2, menu(bar, "ActionProfileMenu").getItems().size());
                } finally {
                    bar.dispose();
                }
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }

    @Test
    public void openWindowListRegistrationExists() {
        FileObject file = FileUtil.getConfigFile("NbFx/Menus/Window/open-windows.dynamic");

        assertNotNull("the open-window list registration was not generated", file);
        assertEquals(Boolean.TRUE, file.getAttribute("separatorBefore"));
        assertEquals(8, file.getAttribute("position"));
    }

    @Test
    public void configureWindowRegistrationKeepsSeparator() {
        FileObject file = FileUtil.getConfigFile("NbFx/Menus/Window/configure-window.dynamic");
        assertNotNull("the Configure Window registration was not generated", file);
        assertEquals(Boolean.TRUE, file.getAttribute("separatorBefore"));
        assertEquals(60, file.getAttribute("position"));
    }

    /** A key map that is kept in memory, and tells when it is changed. */
    private static final class Keys implements org.netbeans.api.nbfx.actions.KeyMap {
        final java.util.Map<String, javafx.scene.input.KeyCombination> kept = new java.util.HashMap<>();
        final List<Runnable> listeners = new java.util.ArrayList<>();

        @Override
        public javafx.scene.input.KeyCombination accelerator(String actionId,
                javafx.scene.input.KeyCombination defaultAccelerator) {
            return kept.containsKey(actionId) ? kept.get(actionId) : defaultAccelerator;
        }

        @Override
        public void setAccelerator(String actionId, javafx.scene.input.KeyCombination accelerator) {
            kept.put(actionId, accelerator);
            List.copyOf(listeners).forEach(Runnable::run);
        }

        @Override
        public void reset(String actionId) {
            kept.remove(actionId);
            List.copyOf(listeners).forEach(Runnable::run);
        }

        @Override
        public java.util.Map<String, javafx.scene.input.KeyCombination> overrides() {
            return kept;
        }

        @Override
        public void addChangeListener(Runnable listener) {
            listeners.add(listener);
        }

        @Override
        public void removeChangeListener(Runnable listener) {
            listeners.remove(listener);
        }
    }

    @Test
    public void anItemHasTheKeysOfTheKeyMapAsTheyAreSet() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject root = configRoot();
            FileObject folder = createFolder(root, "NbFx/Menus/KeysMenu");
            try {
                createRef(folder, "static.ref", "test.static", 10);
                javafx.scene.input.KeyCombination f5 = javafx.scene.input.KeyCombination.keyCombination("Shift+F5");
                Keys keys = new Keys();
                keys.kept.put("test.static", f5);
                ShellMenuBar bar = new ShellMenuBar(new ShellContext(new org.openide.util.lookup.ProxyLookup(
                        Lookups.fixed(keys, resolver()), Lookup.getDefault())));
                try {
                    MenuItem item = menu(bar, "KeysMenu").getItems().get(0);
                    assertEquals("the keys set before the menu was built", f5, item.getAccelerator());

                    javafx.scene.input.KeyCombination r = javafx.scene.input.KeyCombination.keyCombination("Shortcut+Shift+R");
                    keys.setAccelerator("test.static", r);
                    assertEquals("set while it is there, as in the options", r, item.getAccelerator());
                    keys.setAccelerator("test.static", null);
                    assertEquals("removed", null, item.getAccelerator());
                    keys.reset("test.static");
                    assertEquals("as the command gives it: none", null, item.getAccelerator());
                } finally {
                    bar.dispose();
                }
                assertTrue("no longer told", keys.listeners.isEmpty());
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }

    @Test
    public void keysTheMenuBarOfTheSystemLeavesRunTheirItem() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            FileObject root = configRoot();
            FileObject folder = createFolder(root, "NbFx/Menus/LeftMenu");
            try {
                createRef(folder, "static.ref", "test.static", 10);
                Keys keys = new Keys();
                keys.kept.put("test.static", javafx.scene.input.KeyCombination.keyCombination("Shift+Enter"));
                int[] ran = {0};
                ShellCommandResolver counting = id -> "test.static".equals(id)
                        ? new RunnableCommand("test.static", "Static", null, () -> ran[0]++) : null;
                ShellMenuBar bar = new ShellMenuBar(new ShellContext(new org.openide.util.lookup.ProxyLookup(
                        Lookups.fixed(keys, counting), Lookup.getDefault())));
                try {
                    // Shift+Enter is not asked of the menu bar of macOS: the item is run here.
                    javafx.scene.input.KeyEvent shiftEnter = pressed(javafx.scene.input.KeyCode.ENTER, true, false);
                    assertFalse(ShellMenuBar.takenBySystemMenuBar(shiftEnter));
                    bar.pressed(shiftEnter);
                    assertEquals(1, ran[0]);
                    assertTrue(shiftEnter.isConsumed());

                    // Not what something in the window took, and not other keys.
                    javafx.scene.input.KeyEvent taken = pressed(javafx.scene.input.KeyCode.ENTER, true, false);
                    taken.consume();
                    bar.pressed(taken);
                    bar.pressed(pressed(javafx.scene.input.KeyCode.ENTER, false, false));
                    assertEquals(1, ran[0]);

                    // Keys the menu bar of the system takes are its own: not run twice.
                    keys.setAccelerator("test.static",
                            javafx.scene.input.KeyCombination.keyCombination("Shortcut+Enter"));
                    javafx.scene.input.KeyEvent shortcutEnter = pressed(javafx.scene.input.KeyCode.ENTER, false, true);
                    assertTrue(ShellMenuBar.takenBySystemMenuBar(shortcutEnter));
                    bar.pressed(shortcutEnter);
                    assertEquals(1, ran[0]);
                    assertTrue(ShellMenuBar.takenBySystemMenuBar(pressed(javafx.scene.input.KeyCode.UP, true, false)));
                    assertTrue(ShellMenuBar.takenBySystemMenuBar(pressed(javafx.scene.input.KeyCode.F3, false, false)));

                    // In a scene it listens for them, and no longer once disposed there: the
                    // scene of a window can outlive the bar.
                    keys.setAccelerator("test.static",
                            javafx.scene.input.KeyCombination.keyCombination("Shift+Enter"));
                    javafx.scene.layout.Pane content = new javafx.scene.layout.Pane();
                    javafx.scene.Scene scene = new javafx.scene.Scene(content);
                    bar.listenTo(scene);
                    javafx.event.Event.fireEvent(content, pressed(javafx.scene.input.KeyCode.ENTER, true, false));
                    assertEquals(2, ran[0]);
                    javafx.scene.Scene other = new javafx.scene.Scene(new javafx.scene.layout.Pane());
                    bar.listenTo(other);
                    javafx.event.Event.fireEvent(content, pressed(javafx.scene.input.KeyCode.ENTER, true, false));
                    assertEquals("not in the scene it left", 2, ran[0]);
                    bar.dispose();
                    javafx.event.Event.fireEvent(other.getRoot(), pressed(javafx.scene.input.KeyCode.ENTER, true, false));
                    assertEquals("not once disposed", 2, ran[0]);
                    bar.listenTo(other);
                    javafx.event.Event.fireEvent(other.getRoot(), pressed(javafx.scene.input.KeyCode.ENTER, true, false));
                    assertEquals("and not set again afterwards", 2, ran[0]);
                } finally {
                    bar.dispose();
                }
            } finally {
                deleteTree(folder);
            }
            return null;
        });
    }

    private static javafx.scene.input.KeyEvent pressed(javafx.scene.input.KeyCode code, boolean shift,
            boolean shortcut) {
        boolean mac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
        return new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", code, shift,
                shortcut && !mac, false, shortcut && mac);
    }

    private static ShellCommandResolver resolver() {
        return id -> "test.static".equals(id)
                ? new RunnableCommand("test.static", "Static", null, () -> {
                })
                : null;
    }

    private static void deleteTree(FileObject file) {
        if (file == null) {
            return;
        }
        for (FileObject child : file.getChildren()) {
            deleteTree(child);
        }
        try {
            file.delete();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static FileObject configRoot() {
        return FileUtil.getConfigRoot();
    }

    private static FileObject createFolder(FileObject parent, String path) {
        try {
            return FileUtil.createFolder(parent, path);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static FileObject createData(FileObject folder, String name) {
        try {
            return FileUtil.createData(folder, name);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void createRef(FileObject folder, String name, String actionId, int position) {
        FileObject file = createData(folder, name);
        set(file, "actionId", actionId);
        set(file, "position", position);
    }

    private static void createDynamic(FileObject folder, String name, String factory, int position) {
        createDynamic(folder, name, factory, position, null);
    }

    private static void createDynamic(FileObject folder, String name, String factory, int position,
            String displayName) {
        FileObject file = createData(folder, name);
        set(file, "factory", factory);
        set(file, "position", position);
        if (displayName != null) {
            set(file, "displayName", displayName);
        }
    }

    private static void set(FileObject file, String name, Object value) {
        try {
            file.setAttribute(name, value);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static Menu menu(ShellMenuBar bar, String id) {
        for (Menu menu : bar.menuBar().getMenus()) {
            if (id.equals(menu.getId())) {
                return menu;
            }
        }
        return null;
    }

    private static Menu menuContaining(Menu parent, String id) {
        for (MenuItem item : parent.getItems()) {
            if (item instanceof Menu menu) {
                if (id.equals(menu.getId())) {
                    return menu;
                }
                Menu nested = menuContaining(menu, id);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static List<String> texts(Menu menu) {
        return menu.getItems().stream().map(MenuItem::getText).toList();
    }

    private static List<String> itemDescriptions(Menu menu) {
        return menu.getItems().stream()
                .map(item -> item instanceof SeparatorMenuItem ? "---" : item.getText())
                .toList();
    }

    private static final class SubFactory implements DynamicMenu.Factory {

        @Override
        public DynamicMenu create(Lookup context) {
            ObservableList<MenuItem> items = FXCollections.observableArrayList(new MenuItem("Sub"));
            return new DynamicMenu() {
                @Override
                public ObservableList<MenuItem> items() {
                    return items;
                }
            };
        }
    }

    private static final class TestFactory implements DynamicMenu.Factory {

        private final ObservableList<MenuItem> items;
        private boolean disposed;

        TestFactory() {
            this("Dynamic");
        }

        TestFactory(String... texts) {
            items = FXCollections.observableArrayList();
            for (String text : texts) {
                items.add(new MenuItem(text));
            }
        }

        @Override
        public DynamicMenu create(Lookup context) {
            return new DynamicMenu() {
                @Override
                public ObservableList<MenuItem> items() {
                    return items;
                }

                @Override
                public void dispose() {
                    disposed = true;
                }
            };
        }
    }
}
