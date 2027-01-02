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

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.netbeans.api.nbfx.actions.AbstractCommand;
import org.netbeans.api.nbfx.actions.ActionReference;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.CommandsProvider;
import org.openide.util.NbBundle;
import org.openide.util.lookup.ServiceProvider;

/**
 * Contributes Window ▸ Terminal ({@code Shortcut+9}), which opens the Terminal view or brings
 * it to the front with the keyboard in its terminal, and declares its entry in the menu after
 * the one of the Output view.
 */
@ServiceProvider(service = CommandsProvider.class)
@ActionReference(id = TerminalCommandsProvider.SELECT_TERMINAL, path = "Menus/Window", position = 56)
public final class TerminalCommandsProvider implements CommandsProvider {

    /** The id of the command that shows the Terminal view. */
    static final String SELECT_TERMINAL = "selectTerminal";

    @Override
    public Collection<Command> createCommands() {
        return List.of(new SelectTerminal());
    }

    /** Shows the Terminal view. Always enabled. */
    private static final class SelectTerminal extends AbstractCommand {

        /** The menu-size icon; the view's tab draws the one its registration names. */
        private static final Image ICON = new Image(Objects.requireNonNull(
                TerminalCommandsProvider.class.getResource("terminal-16.png")).toExternalForm());

        SelectTerminal() {
            super(SELECT_TERMINAL, NbBundle.getMessage(TerminalCommandsProvider.class, "CTL_SelectTerminalCommand"),
                    new KeyCodeCombination(KeyCode.DIGIT9, KeyCombination.SHORTCUT_DOWN), false);
        }

        @Override
        public Node getIcon() {
            return new ImageView(ICON);
        }

        @Override
        public void run() {
            TerminalViewProvider view = TerminalViewProvider.instance();
            if (view != null) {
                view.show();
            }
        }
    }
}
