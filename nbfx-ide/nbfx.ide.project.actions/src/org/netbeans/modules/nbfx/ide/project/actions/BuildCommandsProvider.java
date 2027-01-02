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
package org.netbeans.modules.nbfx.ide.project.actions;

import org.netbeans.modules.nbfx.ide.actions.IdeActionIds;

import org.netbeans.api.nbfx.actions.ActionIds;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.CommandsProvider;
import org.netbeans.modules.nbfx.project.ui.api.BuildCommands;
import java.util.Collection;
import java.util.List;
import org.openide.util.NbBundle;
import org.openide.util.lookup.ServiceProvider;

/**
 * Contributes the Build / Clean / Rebuild / Test / Run / Javadoc commands, acting on the project in
 * the global action context.
 *
 * @since 1.0
 */
@ServiceProvider(service = CommandsProvider.class)
public final class BuildCommandsProvider implements CommandsProvider {

    /** Runs the selected project in a terminal, wherever the user has their programs. */
    static final String RUN_IN_TERMINAL = "runInTerminal";
    /** Runs the selected project in the Output window, wherever the user has their programs. */
    static final String RUN_IN_OUTPUT = "runInOutput";

    @Override
    public Collection<Command> createCommands() {
        return List.of(
                new BuildCommand(IdeActionIds.BUILD, message("BuildCommand.build"),
                        BuildCommands.BUILD),
                new BuildCommand(IdeActionIds.CLEAN_BUILD, message("BuildCommand.cleanBuild"),
                        BuildCommands.REBUILD),
                new BuildCommand(IdeActionIds.CLEAN, message("BuildCommand.clean"),
                        BuildCommands.CLEAN),
                new BuildCommand(IdeActionIds.TEST, message("BuildCommand.test"),
                        BuildCommands.TEST),
                new BuildCommand(IdeActionIds.RUN, message("BuildCommand.run"),
                        BuildCommands.RUN),
                new BuildCommand(RUN_IN_TERMINAL, message("BuildCommand.runInTerminal"),
                        BuildCommands.RUN, true),
                new BuildCommand(RUN_IN_OUTPUT, message("BuildCommand.runInOutput"),
                        BuildCommands.RUN, false),
                new BuildCommand(IdeActionIds.JAVADOC, message("BuildCommand.javadoc"),
                        BuildCommands.JAVADOC));
    }

    private static String message(String key) {
        return NbBundle.getMessage(BuildCommandsProvider.class, key);
    }
}
