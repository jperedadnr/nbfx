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
package org.netbeans.modules.nbfx.java.navigation;

import org.netbeans.modules.nbfx.ide.actions.IdeActionIds;

import org.netbeans.api.nbfx.actions.ActionIds;
import org.netbeans.api.nbfx.actions.ActionLayerReader;
import org.netbeans.api.nbfx.actions.ActionRegistry;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.FileContextMenuContributor;
import org.netbeans.api.nbfx.actions.ActionRef;
import org.netbeans.modules.nbfx.project.context.ProjectEditorScope;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.api.nbfx.project.ProjectOpener;
import org.netbeans.api.nbfx.project.ProjectRegistry;
import org.netbeans.api.nbfx.terminal.TerminalService;
import org.netbeans.modules.nbfx.platform.shell.DesktopActions;
import org.netbeans.modules.nbfx.ide.file.FileClipboardActions;
import org.netbeans.modules.nbfx.java.navigation.utils.NavigatorIcons;
import org.netbeans.modules.nbfx.java.navigation.utils.PackageScanner;
import org.netbeans.modules.nbfx.java.navigation.utils.RenameActions;
import org.netbeans.modules.nbfx.project.ui.utils.Projects;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javafx.application.Platform;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TreeItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;

import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/**
 * Builds the shared navigator {@link ContextMenu}, driven by a {@link Host} that adapts it to a
 * particular tree (the logical Project view or the physical Files view). The menu content is the
 * same for both views; the host only supplies how a node maps to a {@link FileObject}, whether it is
 * the tree root, whether it can be deleted, and how to delete/open the backing files. Other modules
 * add items for file and folder nodes through {@link FileContextMenuContributor}.
 *
 * @param <T> the tree item value type
 */
final class NavigatorContextMenuFactory<T> {

    /** View-specific hooks the shared menu is built on top of. */
    interface Host<T> {
        /** The {@link FileObject} backing {@code item}, or {@code null} when there is none. */
        FileObject fileOf(TreeItem<T> item);

        /** Whether {@code item} is the tree's root node (offers "Close" instead of clipboard/delete). */
        boolean isRoot(TreeItem<T> item);

        /**
         * Whether {@code item} stands for its folder and all below it, as a folder or a project
         * does, and not only for the files right in it, as a package does. Tells which changed files
         * the version control badge of the item is for.
         */
        default boolean isRecursive(TreeItem<T> item) {
            return true;
        }

        /**
         * The files {@code item} lists when it is a group of chosen files and not a folder - the
         * project files of a project, some of them from folders below its own - or {@code null}
         * when it stands for its folder. The version control badge of a group is for these files.
         */
        default List<FileObject> listedFiles(TreeItem<T> item) {
            return null;
        }

        /**
         * What {@code item} is, for the first line of its tooltip: the name of its file, unless the
         * view has more to say.
         */
        default String describe(TreeItem<T> item) {
            FileObject file = fileOf(item);
            return file == null ? "" : file.getNameExt();
        }

        /**
         * Whether {@code item} stands for a folder to create in - a folder, a package, a project -
         * or is a file in one; not when it only groups other nodes, as the libraries of a project
         * do. Such an item offers what creates in its folder, the New menu.
         */
        default boolean isPlaceToCreate(TreeItem<T> item) {
            return true;
        }

        /** Whether {@code item} can be cut/copied/deleted. */
        boolean isDeletable(TreeItem<T> item);

        /**
         * Whether {@code item} is a project that can be opened on its own — a subproject in the
         * logical view, or a project folder in the physical view. Such nodes offer "Open Project".
         */
        default boolean isProject(TreeItem<T> item) {
            return false;
        }

        /** Confirms and deletes the given items, updating the tree. */
        void deleteItems(List<TreeItem<T>> items);

        /**
         * Opens the given files in the editor. Both views open files identically, so this default
         * suffices; a view only needs to override it if its open behaviour ever diverges.
         */
        default void openFiles(List<FileObject> files) {
            for (FileObject fo : files) {
                PackageScanner.openFile(fo, NavigatorIcons.getFileIconName(fo));
            }
        }
    }

    private final Host<T> host;

    NavigatorContextMenuFactory(Host<T> host) {
        this.host = host;
    }

    /**
     * Builds the context menu for {@code clicked} within the current {@code selection}, or
     * {@code null} when there is nothing actionable.
     */
    ContextMenu create(TreeItem<T> clicked, List<TreeItem<T>> selection) {
        if (selection != null && selection.size() > 1) {
            return createMany(selection);
        }
        FileObject fo = clicked == null ? null : host.fileOf(clicked);
        if (fo == null) {
            return null;
        }
        boolean isFile = !fo.isFolder();
        boolean canCutCopy = host.isDeletable(clicked);
        ContextMenu menu = new ContextMenu();

        if (isFile) {
            if (PackageScanner.isOpenable(fo)) {
                menu.getItems().addAll(
                        openItem(clicked, fo),
                        new SeparatorMenuItem());
            }
            // On a file, what is created is created beside it.
            addCreateItems(menu, clicked, fo.getParent());
            addClipboardItems(menu, fo, canCutCopy);
            menu.getItems().addAll(
                    new SeparatorMenuItem(),
                    deleteItem(clicked),
                    renameItem(fo),
                    new SeparatorMenuItem());
            List<MenuItem> contributed = new ArrayList<>();
            for (FileContextMenuContributor contributor : Lookup.getDefault().lookupAll(FileContextMenuContributor.class)) {
                contributed.addAll(contributor.itemsFor(fo));
            }
            if (!contributed.isEmpty()) {
                menu.getItems().addAll(contributed);
                menu.getItems().add(new SeparatorMenuItem());
            }
        } else if (host.isRoot(clicked)) {
            addCreateItems(menu, clicked, fo);
            menu.getItems().addAll(
                    saveItem(fo),
                    new SeparatorMenuItem(),
                    closeItem(fo));
            if (Projects.openProjects().size() > 1) {
                menu.getItems().add(closeAllItem());
            }
            menu.getItems().add(new SeparatorMenuItem());
            // A project root is a folder too: Find in Projects offers Find... on it, as NetBeans does.
            addFolderContributions(menu, List.of(fo));
        } else {
            // A branch (folder / package).
            if (host.isProject(clicked)) {
                menu.getItems().addAll(openProjectItem(fo), new SeparatorMenuItem());
            }
            addCreateItems(menu, clicked, fo);
            addClipboardItems(menu, fo, canCutCopy);
            menu.getItems().add(new SeparatorMenuItem());
            if (canCutCopy) {
                menu.getItems().addAll(
                        deleteItem(clicked),
                        renameItem(fo),
                        new SeparatorMenuItem());
            }
            addFolderContributions(menu, List.of(fo));
        }
        // Terminal / file-manager actions are available on every node.
        addNavigatorLayerItems(menu, fo);
        menu.getItems().addAll(
                openInTerminalItem(fo),
                showInFileManagerItem(fo));
        return menu;
    }

    /**
     * Adds the layer-registered {@code ContextMenus/Navigator} action references that apply to
     * {@code fo}'s content type (mime), so modules can extend the navigator node menu declaratively
     * with {@code @ActionReference(path = "ContextMenus/Navigator", mimeType = "...")}.
     */
    private static void addNavigatorLayerItems(ContextMenu menu, FileObject fo) {
        List<ActionRef> refs = ActionLayerReader.readForMime("NbFx/ContextMenus/Navigator", fo.getMIMEType());
        if (refs.isEmpty()) {
            return;
        }
        ActionRegistry registry = Lookup.getDefault().lookup(ActionRegistry.class);
        List<MenuItem> items = new ArrayList<>();
        for (ActionRef ref : refs) {
            Command command = registry == null ? null : registry.find(ref.actionId()).orElse(null);
            if (command == null) {
                continue;
            }
            if (ref.separatorBefore() && !items.isEmpty()) {
                items.add(new SeparatorMenuItem());
            }
            MenuItem item = new MenuItem(command.getText());
            item.disableProperty().bind(command.disabledProperty());
            item.setOnAction(e -> command.run());
            items.add(item);
        }
        if (!items.isEmpty()) {
            menu.getItems().add(new SeparatorMenuItem());
            menu.getItems().addAll(items);
        }
    }

    /** Builds a batch menu that operates on all selected items. */
    private ContextMenu createMany(List<TreeItem<T>> selection) {
        List<FileObject> files = new ArrayList<>();
        List<FileObject> openableFiles = new ArrayList<>();
        List<TreeItem<T>> deletable = new ArrayList<>();
        List<FileObject> deletableFiles = new ArrayList<>();
        for (TreeItem<T> item : selection) {
            FileObject fo = host.fileOf(item);
            if (fo == null) {
                continue;
            }
            files.add(fo);
            if (PackageScanner.isOpenable(fo)) {
                openableFiles.add(fo);
            }
            if (host.isDeletable(item)) {
                deletable.add(item);
                deletableFiles.add(fo);
            }
        }
        if (files.isEmpty()) {
            return null;
        }
        ContextMenu menu = new ContextMenu();
        menu.getItems().addAll(
                openManyItem(openableFiles),
                new SeparatorMenuItem(),
                cutManyItem(deletableFiles),
                copyManyItem(deletableFiles),
                new SeparatorMenuItem(),
                deleteManyItem(deletable),
                new SeparatorMenuItem());
        if (files.stream().allMatch(FileObject::isFolder)) {
            addFolderContributions(menu, files);
        }
        menu.getItems().add(showInFileManagerManyItem(files));
        return menu;
    }

    /** The items the registered contributors offer for {@code folders}, in their own section, before the terminal items. */
    private static void addFolderContributions(ContextMenu menu, List<FileObject> folders) {
        List<MenuItem> contributed = new ArrayList<>();
        for (FileContextMenuContributor contributor : Lookup.getDefault().lookupAll(FileContextMenuContributor.class)) {
            contributed.addAll(contributor.itemsForFolders(folders));
        }
        if (!contributed.isEmpty()) {
            menu.getItems().addAll(contributed);
            menu.getItems().add(new SeparatorMenuItem());
        }
    }

    private void addClipboardItems(ContextMenu menu, FileObject fo, boolean canCutCopy) {
        menu.getItems().addAll(
                cutItem(fo, canCutCopy),
                copyItem(fo, canCutCopy),
                pasteItem(fo));
    }

    /** Saves the modified documents of the project rooted at {@code root}, and of no other. */
    private static MenuItem saveItem(FileObject root) {
        MenuItem item = new MenuItem(message("ContextMenu.saveProject"));
        // The menu is built per click, so the state of the clicked project is read here rather
        // than bound to the command, whose enablement follows the selected project.
        item.setDisable(!hasModifiedDocuments(root));
        item.setOnAction(e -> {
            // Save Project acts on the selected project, so the clicked one is selected first.
            Projects.select(root);
            runCommand(IdeActionIds.SAVE_PROJECT);
        });
        return item;
    }

    /** Whether the project rooted at {@code root} has any document with unsaved changes. */
    private static boolean hasModifiedDocuments(FileObject root) {
        if (root == null) {
            return false;
        }
        return ProjectEditorScope.documentsOf(OpenProject.pathOf(root)).stream()
                .anyMatch(document -> document.modifiedProperty().get());
    }

    /** Closes the project rooted at {@code root}: the clicked project, not just any open one. */
    private static MenuItem closeItem(FileObject root) {
        MenuItem item = new MenuItem(message("ContextMenu.close"));
        item.setOnAction(e -> {
            // Close Project acts on the selected project, so the clicked one is selected first.
            Projects.select(root);
            runCommand(IdeActionIds.CLOSE_PROJECT);
        });
        return item;
    }

    private static MenuItem closeAllItem() {
        MenuItem item = new MenuItem(message("ContextMenu.closeAll"));
        item.setOnAction(e -> runCommand(IdeActionIds.CLOSE_ALL_PROJECTS));
        return item;
    }

    private static void runCommand(String actionId) {
        ActionRegistry registry = Lookup.getDefault().lookup(ActionRegistry.class);
        if (registry != null) {
            registry.find(actionId).ifPresent(Command::run);
        }
    }

    /** Opens {@code root} as its own project (used for subprojects shown under a project). */
    private static MenuItem openProjectItem(FileObject root) {
        MenuItem item = new MenuItem(message("ContextMenu.openProject"));
        item.setOnAction(e -> {
            ProjectOpener opener = Lookup.getDefault().lookup(ProjectOpener.class);
            if (opener != null) {
                opener.open(root);
            } else {
                ProjectRegistry registry = Projects.registry();
                if (registry != null) {
                    registry.open(root);
                }
            }
        });
        return item;
    }

    private MenuItem openItem(TreeItem<T> item, FileObject fo) {
        MenuItem menuItem = new MenuItem(message("ContextMenu.open"));
        menuItem.setOnAction(e -> host.openFiles(List.of(fo)));
        return menuItem;
    }

    private MenuItem openManyItem(List<FileObject> files) {
        MenuItem item = new MenuItem(message("ContextMenu.open"));
        item.setDisable(files.isEmpty());
        item.setOnAction(e -> host.openFiles(files));
        return item;
    }

    /**
     * Adds what the registered contributors create in {@code folder}, the New menu, in a section
     * of its own, where {@code clicked} is a place to create in. The tree does not know what is
     * created, or how.
     */
    private void addCreateItems(ContextMenu menu, TreeItem<T> clicked, FileObject folder) {
        // Nothing is created where nothing can be written: in the archive of a library, for one.
        if (folder == null || !folder.isFolder() || !folder.canWrite() || !host.isPlaceToCreate(clicked)) {
            return;
        }
        List<MenuItem> contributed = new ArrayList<>();
        for (FileContextMenuContributor contributor : Lookup.getDefault().lookupAll(FileContextMenuContributor.class)) {
            contributed.addAll(contributor.itemsToCreateIn(folder));
        }
        if (!contributed.isEmpty()) {
            menu.getItems().addAll(contributed);
            menu.getItems().add(new SeparatorMenuItem());
        }
    }

    private static MenuItem cutItem(FileObject fo, boolean enabled) {
        MenuItem item = new MenuItem(message("ContextMenu.cut"));
        item.setAccelerator(shortcut(KeyCode.X));
        item.setDisable(!enabled);
        item.setOnAction(e -> FileClipboardActions.cut(List.of(fo)));
        return item;
    }

    private static MenuItem copyItem(FileObject fo, boolean enabled) {
        MenuItem item = new MenuItem(message("ContextMenu.copy"));
        item.setAccelerator(shortcut(KeyCode.C));
        item.setDisable(!enabled);
        item.setOnAction(e -> FileClipboardActions.copy(List.of(fo)));
        return item;
    }

    private static MenuItem pasteItem(FileObject fo) {
        MenuItem item = new MenuItem(message("ContextMenu.paste"));
        item.setAccelerator(shortcut(KeyCode.V));
        item.setDisable(!FileClipboardActions.canPaste());
        item.setOnAction(e -> FileClipboardActions.paste(pasteTarget(fo)));
        return item;
    }

    private static MenuItem cutManyItem(List<FileObject> files) {
        MenuItem item = new MenuItem(message("ContextMenu.cut"));
        item.setAccelerator(shortcut(KeyCode.X));
        item.setDisable(files.isEmpty());
        item.setOnAction(e -> FileClipboardActions.cut(files));
        return item;
    }

    private static MenuItem copyManyItem(List<FileObject> files) {
        MenuItem item = new MenuItem(message("ContextMenu.copy"));
        item.setAccelerator(shortcut(KeyCode.C));
        item.setDisable(files.isEmpty());
        item.setOnAction(e -> FileClipboardActions.copy(files));
        return item;
    }

    /** Resolves the folder a paste should target: the file object if a folder, else its parent. */
    private static FileObject pasteTarget(FileObject fo) {
        if (fo == null) {
            return null;
        }
        return fo.isFolder() ? fo : fo.getParent();
    }

    private MenuItem deleteItem(TreeItem<T> item) {
        MenuItem menuItem = new MenuItem(message("ContextMenu.delete"));
        menuItem.setAccelerator(new KeyCodeCombination(KeyCode.DELETE));
        menuItem.setOnAction(e -> host.deleteItems(List.of(item)));
        return menuItem;
    }

    private static MenuItem renameItem(FileObject fo) {
        MenuItem item = new MenuItem(message("ContextMenu.rename"));
        item.setAccelerator(new KeyCodeCombination(KeyCode.F2));
        item.setOnAction(e -> RenameActions.rename(fo));
        return item;
    }

    private MenuItem deleteManyItem(List<TreeItem<T>> deletable) {
        MenuItem item = new MenuItem(message("ContextMenu.delete"));
        item.setAccelerator(new KeyCodeCombination(KeyCode.DELETE));
        item.setDisable(deletable.isEmpty());
        item.setOnAction(e -> host.deleteItems(deletable));
        return item;
    }

    private static MenuItem openInTerminalItem(FileObject fo) {
        MenuItem item = new MenuItem(message("ContextMenu.openInTerminal"));
        item.setOnAction(e -> runAfterHiding(item, () -> {
            File file = FileUtil.toFile(fo);
            if (file == null) {
                return;
            }
            // The terminal of the application, in the folder of the file; the one of the system where it has none.
            TerminalService terminals = Lookup.getDefault().lookup(TerminalService.class);
            File folder = file.isDirectory() ? file : file.getParentFile();
            if (terminals != null && terminals.isSupported() && folder != null) {
                terminals.open(folder.toPath());
            } else {
                DesktopActions.openInTerminal(file);
            }
        }));
        return item;
    }

    private static MenuItem showInFileManagerItem(FileObject fo) {
        MenuItem item = new MenuItem(DesktopActions.revealLabel());
        item.setOnAction(e -> runAfterHiding(item, () -> {
            File file = FileUtil.toFile(fo);
            if (file != null) {
                DesktopActions.showInFileManager(file);
            }
        }));
        return item;
    }

    private static MenuItem showInFileManagerManyItem(List<FileObject> files) {
        MenuItem item = new MenuItem(DesktopActions.revealLabel());
        item.setOnAction(e -> runAfterHiding(item, () -> {
            for (FileObject fo : files) {
                File file = FileUtil.toFile(fo);
                if (file != null) {
                    DesktopActions.showInFileManager(file);
                }
            }
        }));
        return item;
    }

    /** Hides the menu item's owning context menu before running {@code action}. */
    private static void runAfterHiding(MenuItem item, Runnable action) {
        ContextMenu popup = item.getParentPopup();
        if (popup != null) {
            popup.hide();
        }
        Platform.runLater(action);
    }

    private static KeyCodeCombination shortcut(KeyCode code) {
        return new KeyCodeCombination(code, KeyCombination.SHORTCUT_DOWN);
    }

    private static String message(String key) {
        return NbBundle.getMessage(NavigatorContextMenuFactory.class, key);
    }
}
