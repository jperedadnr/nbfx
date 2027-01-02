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
package org.netbeans.modules.nbfx.java.j2seproject;

import org.netbeans.modules.nbfx.project.ui.api.BuildActionProvider;
import org.netbeans.modules.nbfx.project.ui.api.BuildOutput;
import org.netbeans.modules.nbfx.project.ui.api.BuildCommands;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.netbeans.spi.project.ProjectServiceProvider;
import org.openide.util.lookup.ServiceProvider;

/**
 * Ant build commands. A NetBeans module (apisupport) project - recognised by its
 * {@code nbproject/project.xml} - uses the harness targets; a plain Ant project uses the
 * conventional {@code jar}/{@code test}/{@code javadoc} targets.
 */
@ServiceProvider(service = BuildActionProvider.class)
@ProjectServiceProvider(service = BuildActionProvider.class, projectType = {
    "org-netbeans-modules-apisupport-project",
    "org-netbeans-modules-apisupport-project-suite",
    "org-netbeans-modules-java-j2seproject"
})
public final class AntBuildActionProvider implements BuildActionProvider {

    @Override
    public String projectTypeId() {
        return "ant";
    }

    /** Ant runs as an {@code ant} process, which the build module starts: its Run can run in a terminal. */
    @Override
    public boolean runsAsProcesses(String command) {
        return true;
    }

    @Override
    public String[] getSupportedActions() {
        return new String[] {
            BuildCommands.BUILD, BuildCommands.CLEAN, BuildCommands.REBUILD,
            BuildCommands.RUN, BuildCommands.TEST, BuildCommands.JAVADOC
        };
    }

    @Override
    public List<String> commandLine(Path dir, String command) {
        boolean netbeansModule = Files.isRegularFile(dir.resolve("nbproject").resolve("project.xml"));
        if (netbeansModule) {
            return switch (command) {
                case BuildCommands.BUILD -> List.of("ant", "build");
                case BuildCommands.CLEAN -> List.of("ant", "clean");
                case BuildCommands.REBUILD -> List.of("ant", "clean", "build");
                case BuildCommands.RUN -> List.of("ant", "run");
                case BuildCommands.TEST -> List.of("ant", "test-unit");
                case BuildCommands.JAVADOC -> List.of("ant", "javadoc-nb");
                default -> null;
            };
        }
        return switch (command) {
            case BuildCommands.BUILD -> List.of("ant", "jar");
            case BuildCommands.CLEAN -> List.of("ant", "clean");
            case BuildCommands.REBUILD -> List.of("ant", "clean", "jar");
            case BuildCommands.RUN -> List.of("ant", "run");
            case BuildCommands.TEST -> List.of("ant", "test");
            case BuildCommands.JAVADOC -> List.of("ant", "javadoc");
            default -> null;
        };
    }

    /** A target as Ant announces it: its name and a colon, alone on the line. */
    private static final Pattern TARGET = Pattern.compile("[^\\s:\\[\\]]+:");

    /**
     * Ant's own lines, as NetBeans shows them: the target names muted, the result green or red.
     * Ant writes what it logs as an error, and the reason of a failed build, to its error stream,
     * which the runner shows as errors.
     */
    @Override
    public BuildOutput.Kind lineKind(String line) {
        if (line.startsWith("BUILD SUCCESSFUL")) {
            return BuildOutput.Kind.SUCCESS;
        }
        if (line.startsWith("BUILD FAILED")) {
            return BuildOutput.Kind.ERROR;
        }
        return TARGET.matcher(line).matches() ? BuildOutput.Kind.MUTED : BuildOutput.Kind.NORMAL;
    }
}
