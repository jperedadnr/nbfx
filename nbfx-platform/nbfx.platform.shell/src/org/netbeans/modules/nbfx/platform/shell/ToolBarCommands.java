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

import org.netbeans.api.nbfx.shell.ShellIconProvider;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.netbeans.api.nbfx.actions.ActionRegistry;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.CommandCategories;
import org.netbeans.api.nbfx.shell.ShellContext;
import org.openide.util.NbBundle;

/**
 * The commands a tool bar can be given: all that are registered and have a name and an icon, by category. The
 * category is the one the command says, or else the menu it is in, or else its tool bar: as
 * {@link CommandCategories} tells it, for the Keymap of the options too.
 *
 * @since 1.0
 */
final class ToolBarCommands {

    /** A name, and the commands under it. */
    record Category(String name, List<Command> commands) {
    }

    private ToolBarCommands() {
    }

    /** Those for the bar {@code bar}. */
    static List<Category> offered(ShellContext context, String bar) {
        CommandCategories places = CommandCategories.read(context.profile().id());
        Map<String, Command> commands = new HashMap<>();
        Set<String> ids = new LinkedHashSet<>(places.placed());
        ActionRegistry registry = context.actions();
        if (registry != null) {
            // As they are registered: one resolved for this window listens to its editor.
            registry.getCommands().forEach(command -> commands.put(command.getId(), command));
            registry.getCommands().forEach(command -> ids.add(command.getId()));
        }
        Map<String, List<Command>> categories = new LinkedHashMap<>();
        List<Command> others = new ArrayList<>();
        for (String id : ids) {
            Command command = commands.containsKey(id) ? commands.get(id) : context.command(id);
            if (command == null || command.getText() == null || command.getText().isBlank()
                    || !context.profile().includeToolBarItem(bar, id)
                    || ShellToolBars.icon(context, command, ShellIconProvider.TOOLBAR_SIZE) == null) {
                continue;
            }
            String category = places.of(command);
            if (category == null) {
                others.add(command);
            } else {
                categories.computeIfAbsent(category, name -> new ArrayList<>()).add(command);
            }
        }
        // Also one with the name of another: by its name alone it is not known to do the same.
        others.sort(Comparator.comparing(Command::getText));
        List<Category> offered = new ArrayList<>();
        categories.forEach((name, those) -> offered.add(new Category(name, List.copyOf(those))));
        if (!others.isEmpty()) {
            offered.add(new Category(NbBundle.getMessage(ToolBarCommands.class, "ToolBarCustomizer.other"),
                    List.copyOf(others)));
        }
        return List.copyOf(offered);
    }

}
