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
package org.netbeans.modules.nbfx.platform.terminal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import org.netbeans.api.nbfx.icons.ThemedImageView;
import org.netbeans.api.nbfx.options.OptionsDisplayer;
import org.netbeans.api.nbfx.view.ViewTabPane;
import org.netbeans.api.nbfx.views.TabPaneActivation;
import org.openide.util.NbBundle;

/**
 * The content of the Terminal view: the terminals, one a tab, beside a tool bar that opens
 * another and shows their settings, the Terminal page of the Options window. As the Output view does with one console, one
 * terminal alone hides its tab header and the view's {@linkplain #titleProperty() title} names
 * it. Closing a tab ends what runs in its terminal; with none left the view says so, and the
 * tool bar stays to open one.
 */
final class TerminalPane extends BorderPane {

    /** Starts what runs in a new terminal: a shell, in a folder. */
    interface Starter {

        /** A session with a shell in {@code directory}, as large as a terminal is before it is shown. */
        TerminalSession start(Path directory) throws IOException;
    }

    /** In the properties of a tab, the id of the run it shows; in those of its view, the run. */
    private static final Object RUN_ID = new Object();
    private static final Object RUN = new Object();
    private static final PseudoClass TERMINAL_TABS = PseudoClass.getPseudoClass("terminal-tabs");
    /** The tab pane holds one terminal: its header is hidden and the view's own tab names the terminal. */
    private static final PseudoClass SINGLE = PseudoClass.getPseudoClass("single");

    private final Starter starter;
    private final TerminalSettings settings;
    private final Path home;
    private final TabPane tabs = new ViewTabPane();
    private final Button newTerminal = button("new", "TIP_NewTerminal");
    private final Button settingsButton = button("options", "TIP_TerminalSettings");
    private final Label empty = new Label(message("LBL_NoTerminal"));
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(this, "title", message("Terminal.title"));

    /**
     * @param starter starts the shell of a terminal
     * @param home    the folder of a terminal opened from the tool bar
     */
    TerminalPane(Starter starter, Path home) {
        this(starter, home, new TerminalSettings());
    }

    /**
     * @param starter  starts the shell of a terminal
     * @param home     the folder of a terminal opened from the tool bar
     * @param settings the font and the colours of the terminals
     */
    TerminalPane(Starter starter, Path home, TerminalSettings settings) {
        this.settings = Objects.requireNonNull(settings);
        this.starter = Objects.requireNonNull(starter);
        this.home = Objects.requireNonNull(home);
        getStyleClass().add("terminal-pane");
        getStylesheets().add(Objects.requireNonNull(TerminalPane.class.getResource("terminal.css")).toExternalForm());

        // As the panes of the main window, the selected tab marked while the focus is in the terminal.
        TabPaneActivation.markActiveOnFocus(tabs);
        tabs.pseudoClassStateChanged(TERMINAL_TABS, true);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        tabs.setTabDragPolicy(TabPane.TabDragPolicy.REORDER);
        // The keyboard is for the terminal in front, never for the tabs: the pane the view is
        // docked in looks for what takes it, and a tab header that is pressed takes it too.
        tabs.setFocusTraversable(false);
        tabs.focusedProperty().subscribe(focused -> {
            if (focused) {
                Platform.runLater(this::focusTerminal);
            }
        });
        empty.getStyleClass().add("terminal-empty");
        StackPane.setAlignment(empty, Pos.CENTER);
        // Of the tabs and what is said without them, the one hidden takes no room.
        empty.managedProperty().bind(empty.visibleProperty());
        tabs.managedProperty().bind(tabs.visibleProperty());
        setCenter(new StackPane(empty, tabs));

        newTerminal.setOnAction(event -> open(this.home));
        // The Terminal page of the Options window, in an application that has one.
        settingsButton.setDisable(OptionsDisplayer.getDefault() == null);
        settingsButton.setOnAction(event -> TerminalView.showSettings());
        ToolBar bar = new ToolBar(newTerminal, settingsButton);
        bar.setOrientation(Orientation.VERTICAL);
        bar.getStyleClass().add("terminal-toolbar");
        bar.setMinHeight(0);
        setLeft(bar);

        tabs.getTabs().subscribe(this::updateHeader);
        // The terminal of the tab that comes to the front takes the keyboard, if the view had it.
        tabs.getSelectionModel().selectedItemProperty().subscribe(tab -> {
            if (tab != null && tabs.getScene() != null && tabs.getScene().getFocusOwner() != null
                    && isInside(tabs.getScene().getFocusOwner())) {
                Platform.runLater(tab.getContent()::requestFocus);
            }
        });
        updateHeader();
    }

    private boolean isInside(javafx.scene.Node node) {
        for (javafx.scene.Node at = node; at != null; at = at.getParent()) {
            if (at == this) {
                return true;
            }
        }
        return false;
    }

    /**
     * The title of the tab holding this view: "Terminal", or "Terminal - <em>name</em>" while
     * there is one terminal, whose own tab header is then hidden.
     */
    ReadOnlyStringProperty titleProperty() {
        return title.getReadOnlyProperty();
    }

    /**
     * Opens another terminal, with a shell in {@code directory}, in front of the others and
     * with the keyboard in it. A shell that does not start leaves a terminal that says why.
     */
    Tab open(Path directory) {
        TerminalView view = new TerminalView(settings);
        Tab tab = new Tab();
        view.setOnNewTerminal(() -> openBeside(view));
        view.setOnClose(() -> closeTab(tab));
        Runnable start = () -> view.setSession(start(directory));
        view.setOnEnterWhenEnded(start);
        start.run();
        // Named by what runs in it, when that says its name, and by its folder until then.
        String folder = nameOf(directory);
        tab.textProperty().bind(view.titleProperty().map(named -> named.isBlank() ? folder : named).orElse(folder));
        tab.setContent(view);
        tab.setOnClosed(event -> close(view));
        tab.setContextMenu(tabMenu(tab));
        tab.textProperty().subscribe(this::updateHeader);
        tabs.getTabs().add(tab);
        tabs.getSelectionModel().select(tab);
        Platform.runLater(view::requestFocus);
        return tab;
    }

    /**
     * Opens another terminal in the folder the shell of {@code view} is in now, as New Tab of
     * its menu does: where the user is working. In the folder of the tool bar's when that is
     * not known, or is no folder any more. The folder is asked for off this thread, and the
     * terminal opens once it is known.
     */
    void openBeside(TerminalView view) {
        TerminalSession session = view.session();
        if (session == null) {
            open(home);
            return;
        }
        session.askDirectory().thenAccept(directory -> {
            Runnable open = () -> open(directory != null && Files.isDirectory(directory) ? directory : home);
            if (Platform.isFxApplicationThread()) {
                open.run();
            } else {
                Platform.runLater(open);
            }
        });
    }

    /**
     * Shows the terminal of a run in a tab named {@code title}: the tab of the run with the same
     * {@code id} before it, which ends, or else a new one. Enter in it, once the run finished,
     * does {@code again}.
     */
    Tab show(DefaultTerminalRun run, String id, String title, Runnable again) {
        Tab tab = tabs.getTabs().stream().filter(open -> id.equals(open.getProperties().get(RUN_ID)))
                .findFirst().orElse(null);
        TerminalView view;
        if (tab != null) {
            view = (TerminalView) tab.getContent();
            close(view);
        } else {
            view = new TerminalView(settings);
            tab = new Tab();
            Tab made = tab;
            tab.getProperties().put(RUN_ID, id);
            view.setOnNewTerminal(() -> open(home));
            view.setOnClose(() -> closeTab(made));
            tab.setContent(view);
            tab.setOnClosed(event -> close(view));
            tab.setContextMenu(tabMenu(tab));
            tab.textProperty().subscribe(this::updateHeader);
            tabs.getTabs().add(tab);
        }
        view.getProperties().put(RUN, run);
        view.setNamedByProgram(false);
        view.setSession(run.session());
        view.setOnEnterWhenEnded(again);
        tab.textProperty().unbind();
        tab.textProperty().bind(view.titleProperty().map(named -> named.isBlank() ? title : named).orElse(title));
        tabs.getSelectionModel().select(tab);
        Platform.runLater(view::requestFocus);
        return tab;
    }

    private TerminalSession start(Path directory) {
        try {
            return starter.start(directory);
        } catch (IOException | RuntimeException ex) {
            TerminalSession failed = new TerminalSession(80, 24, 0);
            failed.ended(NbBundle.getMessage(TerminalPane.class, "Terminal.failed", ex.getMessage()));
            return failed;
        }
    }

    private static String nameOf(Path directory) {
        Path name = directory.toAbsolutePath().normalize().getFileName();
        return name == null ? directory.toString() : name.toString();
    }

    /** Ends what runs in the terminal of a tab that is gone. */
    private static void close(TerminalView view) {
        TerminalSession session = view.getSession();
        view.setSession(null);
        if (view.getProperties().remove(RUN) instanceof DefaultTerminalRun run) {
            // No further step of the run starts.
            run.close();
        }
        if (session != null) {
            session.close();
        }
    }

    private void closeTab(Tab tab) {
        if (tabs.getTabs().remove(tab)) {
            close((TerminalView) tab.getContent());
        }
    }

    /** The menu of a tab, as the Output view has it: Close Tab, Close All Tabs, Close Other Tabs. */
    private ContextMenu tabMenu(Tab tab) {
        MenuItem close = new MenuItem(message("CTX_CloseTab"));
        close.setOnAction(event -> closeTab(tab));
        MenuItem closeAll = new MenuItem(message("CTX_CloseAllTabs"));
        closeAll.setOnAction(event -> List.copyOf(tabs.getTabs()).forEach(this::closeTab));
        MenuItem closeOthers = new MenuItem(message("CTX_CloseOtherTabs"));
        closeOthers.setOnAction(event -> List.copyOf(tabs.getTabs()).stream()
                .filter(other -> other != tab)
                .forEach(this::closeTab));
        return new ContextMenu(close, closeAll, closeOthers);
    }

    /** Ends what runs in every terminal, and closes them. */
    void closeAll() {
        List.copyOf(tabs.getTabs()).forEach(this::closeTab);
    }

    private void updateHeader() {
        int count = tabs.getTabs().size();
        tabs.setVisible(count > 0);
        empty.setVisible(count == 0);
        tabs.pseudoClassStateChanged(SINGLE, count == 1);
        title.set(count == 1 && tabs.getTabs().get(0).getText() != null
                ? NbBundle.getMessage(TerminalPane.class, "Terminal.title.single", tabs.getTabs().get(0).getText())
                : message("Terminal.title"));
    }

    /** Gives the keyboard to the terminal in front, if there is one. */
    void focusTerminal() {
        Tab selected = tabs.getSelectionModel().getSelectedItem();
        if (selected != null) {
            selected.getContent().requestFocus();
        }
    }

    /** The inner tab pane, for the provider and for tests. */
    TabPane tabs() {
        return tabs;
    }

    /** The button that opens another terminal, for tests. */
    Button newTerminalButton() {
        return newTerminal;
    }

    /** The button of the settings of the terminal, for tests. */
    Button settingsButton() {
        return settingsButton;
    }

    /**
     * A tool bar button with the icon {@code icons/<icon>.png}, drawn from its {@code _dark}
     * counterpart, where it has one, under a dark theme. The icons are NetBeans' (Apache 2.0):
     * {@code new} is the console of the view's icon with the green plus of the Add icon of the
     * Team menu, drawn in {@code new.svg} and from it at 64 pixels, and {@code options} the one
     * of the tool bar of the Output view.
     */
    private static Button button(String icon, String tooltipKey) {
        ThemedImageView view = new ThemedImageView();
        view.setIcon(TerminalPane.class, "icons/" + icon + ".png");
        view.setFitWidth(16);
        view.setFitHeight(16);
        view.setPreserveRatio(true);
        Button button = new Button();
        button.setGraphic(view);
        button.setTooltip(new Tooltip(message(tooltipKey)));
        button.getStyleClass().add("terminal-tool-button");
        button.setFocusTraversable(false);
        return button;
    }

    private static String message(String key) {
        return NbBundle.getMessage(TerminalPane.class, key);
    }
}
