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

import org.openide.util.NbBundle;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.netbeans.api.nbfx.actions.ContextSensitiveCommand;
import org.netbeans.api.nbfx.actions.ActionContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.modules.nbfx.project.context.ProjectContext;
import org.netbeans.modules.nbfx.ide.build.BuildActions;
import org.netbeans.modules.nbfx.ide.build.BuildRunner;
import org.netbeans.modules.nbfx.ide.build.BuildTool;
import java.nio.file.Paths;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * A build command (Build / Clean / Rebuild / Test / Run / Javadoc) acting on the project in the global
 * action context, or on the module of it that the selection is in.
 * <p>
 * Enablement is derived from the context through {@link ProjectContext} (the project owning the
 * selected file or active editor document) and the {@code BuildActionProvider} of the project or the
 * module, so the command is disabled when there is no project or the project type does not support
 * the command - instead of the previous always-on behaviour.
 *
 * @since 1.0
 */
final class BuildCommand extends ContextSensitiveCommand {

    private final String command;
    /** Where the command runs: in a terminal, in the Output window, or with {@code null} where the user has their programs. */
    private final Boolean terminal;

    BuildCommand(String id, String text, String command) {
        this(id, text, command, null);
    }

    /**
     * A command that runs in the place told, whatever the user has their programs in: with
     * {@code terminal} in a terminal of the application, enabled only for a project that can
     * run there, and without in the Output window.
     */
    BuildCommand(String id, String text, String command, Boolean terminal) {
        super(id, text, FileObject.class, EditorDocument.class);
        this.command = command;
        this.terminal = terminal;
    }

    @Override
    protected boolean isEnabled(ActionContext context) {
        Target target = target(context);
        if (target == null || !BuildActions.isEnabled(target.dir(), command)) {
            return false;
        }
        return !Boolean.TRUE.equals(terminal) || BuildRunner.canRunInTerminal(target.dir());
    }

    @Override
    public void run() {
        run(context());
    }

    @Override
    protected void run(ActionContext context) {
        Target target = target(context);
        if (target == null) {
            return;
        }
        // The console and the terminal of a run are named alike wherever it was asked for.
        String name = NbBundle.getMessage(BuildCommand.class, "BuildCommand." + command) + " " + target.name();
        if (terminal == null) {
            BuildRunner.run(target.dir(), command, getText() + " " + target.name());
        } else {
            BuildRunner.run(target.dir(), command, name, terminal);
        }
    }

    /** What a command acts on: the folder of a project or of a module of it, and what it is called. */
    private record Target(Path dir, String name) {
    }

    /**
     * What the command acts on in {@code context}: the module the selected file or folder, or
     * the document of the editor, is in, and the open project where that is in no module of
     * it. A module is named by its folder, as the menu of that folder names it.
     */
    private static Target target(ActionContext context) {
        if (context == null) {
            return null;
        }
        FileObject file = context.lookup(FileObject.class);
        EditorDocument document = context.lookup(EditorDocument.class);
        if (file == null && document != null) {
            file = document.getFileObject();
        }
        OpenProject project = ProjectContext.projectOf(file);
        if (project == null) {
            return null;
        }
        Path root = Paths.get(project.getPath());
        File selected = FileUtil.toFile(file);
        Path module = selected == null ? root : module(root, selected.toPath());
        return new Target(module, module == root ? project.getDisplayName() : module.getFileName().toString());
    }

    /**
     * The folder a command acts on for {@code selected}, a file or a folder of the project at
     * {@code root}: the nearest folder from it up that is a module - one with the file a build
     * tool builds from, the tool of the project where that has one -, and {@code root} itself
     * when there is none below it. A module that is not opened on its own is a part of its
     * project, and it is the module that is built and run, not all of the project: the root
     * of several modules may have nothing to run.
     */
    static Path module(Path root, Path selected) {
        Path top = root.toAbsolutePath().normalize();
        Path at = selected.toAbsolutePath().normalize();
        if (!Files.isDirectory(at)) {
            at = at.getParent();
        }
        BuildTool tool = BuildTool.detect(top);
        while (at != null && at.startsWith(top) && !at.equals(top)) {
            BuildTool here = BuildTool.detect(at);
            if (here != BuildTool.UNKNOWN && (tool == BuildTool.UNKNOWN || here == tool)) {
                return at;
            }
            at = at.getParent();
        }
        return root;
    }
}
