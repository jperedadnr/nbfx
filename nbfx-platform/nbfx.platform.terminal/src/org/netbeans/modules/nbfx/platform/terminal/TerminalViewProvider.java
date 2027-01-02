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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.netbeans.api.nbfx.view.ViewManager;
import org.netbeans.api.nbfx.view.ViewProvider;
import org.netbeans.api.nbfx.views.DockLocation;
import org.netbeans.api.nbfx.views.ViewRegistration;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;
import org.openide.util.lookup.ServiceProvider;

/**
 * The Terminal view: a dockable tab, opening along the bottom of the main area by default, with
 * the terminals of the application, each running the shell of the user. Shown for the first
 * time, or with no terminal left, it opens one in the home folder of the user; once a shell
 * has ended, Enter in its terminal starts another.
 * <p>
 * Where the execution service has no pseudo-terminals the view says so.
 */
@ServiceProvider(service = ViewProvider.class)
@ViewRegistration(id = TerminalViewProvider.ID, displayName = "Terminal",
        iconName = "org/netbeans/modules/nbfx/platform/terminal/terminal.png",
        location = DockLocation.CENTER_BOTTOM, position = 40)
public final class TerminalViewProvider implements ViewProvider {

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");

    /** The stable id of the view, used by the layout persistence and the view manager. */
    public static final String ID = "terminal";

    private Node view;
    /** The terminals, or {@code null} before the view is made and where there are no pseudo-terminals. */
    private TerminalPane pane;
    private final StringProperty title = new SimpleStringProperty(this, "title",
            NbBundle.getMessage(TerminalViewProvider.class, "Terminal.title"));

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getTitle() {
        return NbBundle.getMessage(TerminalViewProvider.class, "Terminal.title");
    }

    @Override
    public DockLocation getDefaultLocation() {
        return DockLocation.CENTER_BOTTOM;
    }

    /** The tab title: the view's once there is one, the plain name of the view until then. */
    @Override
    public ObservableValue<String> titleProperty() {
        return title;
    }

    /** The view, with a terminal in the home folder when it is made by being shown. */
    @Override
    public synchronized Node getView() {
        boolean made = view == null;
        Node content = content();
        if (made && pane != null) {
            pane.open(home());
        }
        return content;
    }

    /**
     * The tab of the view was closed: what runs in its terminals ends with it, and the view
     * shown again starts with a new one.
     */
    @Override
    public void viewClosed() {
        if (pane != null) {
            pane.closeAll();
        }
    }

    /** The view, made without a terminal: whoever asks opens the one it wants. */
    private synchronized Node content() {
        if (view == null) {
            ExecutionService execution = Lookup.getDefault().lookup(ExecutionService.class);
            if (execution == null || !execution.isPtySupported()) {
                Label none = new Label(NbBundle.getMessage(TerminalViewProvider.class, "Terminal.unsupported"));
                none.getStyleClass().add("terminal-empty");
                StackPane unsupported = new StackPane(none);
                unsupported.getStylesheets().add(TerminalViewProvider.class.getResource("terminal.css").toExternalForm());
                view = unsupported;
            } else {
                TerminalSettings settings = TerminalSettings.getDefault();
                pane = new TerminalPane(directory -> TerminalSession.start(execution, shell(directory), 80, 24,
                        settings.historyProperty().get(),
                        exit -> NbBundle.getMessage(TerminalViewProvider.class, "Terminal.ended", exit)),
                        home(), settings);
                title.bind(pane.titleProperty());
                view = pane;
            }
        }
        return view;
    }

    /** Whether the view has terminals on this system. Any thread. */
    static boolean isSupported() {
        ExecutionService execution = Lookup.getDefault().lookup(ExecutionService.class);
        return execution != null && execution.isPtySupported();
    }

    /**
     * Brings the view on screen with the keyboard in its terminal, opening one in the home
     * folder if it has none. Must run on the JavaFX Application Thread.
     */
    public void show() {
        content();
        if (pane != null && pane.tabs().getTabs().isEmpty()) {
            pane.open(home());
        }
        reveal();
        if (pane != null) {
            pane.focusTerminal();
        }
    }

    /**
     * Opens another terminal in {@code directory}, or in the home folder when that is no
     * folder, and brings the view on screen. Must run on the JavaFX Application Thread.
     */
    public void open(Path directory) {
        content();
        if (pane == null) {
            return;
        }
        reveal();
        pane.open(Files.isDirectory(directory) ? directory : home());
    }

    /**
     * Shows the terminal of a run in a tab named {@code title}, that of the run with the same
     * {@code id} before it if there is one, and brings the view on screen with the keyboard in
     * it. Must run on the JavaFX Application Thread.
     */
    void show(DefaultTerminalRun run, String id, String title, Runnable again) {
        content();
        if (pane == null) {
            run.close();
            return;
        }
        reveal();
        pane.show(run, id, title, again);
    }

    private void reveal() {
        ViewManager manager = Lookup.getDefault().lookup(ViewManager.class);
        if (manager != null) {
            manager.show(this);
        }
    }

    /** The registered instance, or {@code null} when there is none. */
    static TerminalViewProvider instance() {
        return Lookup.getDefault().lookupAll(ViewProvider.class).stream()
                .filter(TerminalViewProvider.class::isInstance)
                .map(TerminalViewProvider.class::cast)
                .findFirst()
                .orElse(null);
    }

    private static Path home() {
        Path home = Path.of(System.getProperty("user.home", "."));
        return Files.isDirectory(home) ? home : Path.of(".").toAbsolutePath().normalize();
    }

    /**
     * The shell of the user in {@code directory}, as a terminal starts it: the one
     * {@code SHELL} names, as a login shell so that it reads what sets up the user's
     * environment. On Windows, where nothing names the shell of a user, PowerShell - the one
     * installed apart ({@code pwsh}) before the one Windows comes with - and the command
     * prompt where there is neither.
     */
    static ExecutionDescriptor shell(Path directory) {
        if (WINDOWS) {
            return ExecutionDescriptor.of(windowsShell(System.getenv("PATH"), System.getenv("COMSPEC")), directory)
                    .withEnvironment(Map.of("TERM_PROGRAM", "nbfx", "COLORTERM", "truecolor"));
        }
        String shell = System.getenv("SHELL");
        if (shell == null || shell.isBlank() || !Files.isExecutable(Path.of(shell))) {
            shell = "/bin/sh";
        }
        return ExecutionDescriptor.of(List.of(shell, "-l"), directory)
                .withEnvironment(Map.of("TERM_PROGRAM", "nbfx", "COLORTERM", "truecolor"));
    }

    /**
     * What PowerShell runs when the terminal starts it, after the profile of the user: its
     * prompt, whatever it is by then, is kept and called as before, and says first which folder
     * the shell is in (OSC 9;9). PowerShell has a folder of its own, which is not that of its
     * process: nothing but the shell can tell it, and New Tab and the paths written on the
     * terminal go by it. No quote of the other kind in it: it is one argument of a command line.
     */
    static final String POWERSHELL_SAYS_ITS_FOLDER = "$global:__nbfxPrompt = $function:prompt; "
            + "function global:prompt { "
            + "$l = $executionContext.SessionState.Path.CurrentLocation; "
            + "if ($l.Provider.Name -eq 'FileSystem') { [Console]::Write(('{0}]9;9;{1}{0}\\' -f [char]27, $l.ProviderPath)) }; "
            + "& $global:__nbfxPrompt }";

    /**
     * The command of the shell of a terminal on Windows, given the folders programs are looked
     * for in and the command prompt Windows names: the first of {@code pwsh.exe} and
     * {@code powershell.exe} found there, without the lines it greets with, or else that
     * command prompt. PowerShell is started with {@link #POWERSHELL_SAYS_ITS_FOLDER}.
     */
    static List<String> windowsShell(String path, String comspec) {
        for (String name : List.of("pwsh.exe", "powershell.exe")) {
            for (String folder : (path == null ? "" : path).split(java.io.File.pathSeparator)) {
                try {
                    if (!folder.isBlank() && Files.isRegularFile(Path.of(folder.strip(), name))) {
                        return List.of(Path.of(folder.strip(), name).toString(), "-NoLogo", "-NoExit", "-Command", POWERSHELL_SAYS_ITS_FOLDER);
                    }
                } catch (java.nio.file.InvalidPathException ex) {
                    // Not a folder to look in.
                }
            }
        }
        return List.of(comspec == null || comspec.isBlank() ? "cmd.exe" : comspec);
    }
}
