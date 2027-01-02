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
package org.netbeans.modules.nbfx.ide.build;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The program of a command line as Windows starts it. A process is started there by the name of a
 * file and, of a name with no extension, only a {@code .exe} is looked for: {@code ant},
 * {@code mvn} and {@code gradle} are {@code ant.bat}, {@code mvn.cmd} and {@code gradle.bat},
 * which a command prompt finds by the extensions of {@code PATHEXT} and a process does not. Nor
 * is the {@code mvnw} of a project a program there, while the {@code mvnw.cmd} beside it is.
 * So the program is looked for as a command prompt would, and named by its file - but for one
 * thing, on purpose: a bare name is looked for in the folders of {@code PATH} only, and not in
 * the folder of the project first, as a command prompt does in the folder it is in. A project
 * is no place to take a program from by its name alone.
 */
final class Programs {

    /** What {@code PATHEXT} is where it is not set. */
    private static final String EXTENSIONS = ".COM;.EXE;.BAT;.CMD";

    private Programs() {
    }

    /**
     * The command line of {@code step} with its program named as this system starts it: as it
     * is anywhere but on Windows, and there when nothing is found for it.
     */
    static List<String> startable(BuildProcess step) {
        if (File.separatorChar != '\\') {
            return step.commandLine();
        }
        String path = variable(step.environment(), "PATH");
        String extensions = variable(step.environment(), "PATHEXT");
        return resolve(step.commandLine(), step.directory(), folders(path, ';'),
                List.of((extensions == null || extensions.isBlank() ? EXTENSIONS : extensions).split(";")));
    }

    /**
     * The folders of {@code path}, a {@code PATH} with {@code separator} between its entries,
     * in their order. An entry may be written in quotes there, all of it or a part, and the
     * quotes are no part of its name; between them a separator is one more character of it.
     */
    static List<Path> folders(String path, char separator) {
        List<Path> folders = new ArrayList<>();
        StringBuilder entry = new StringBuilder();
        boolean quoted = false;
        String all = path == null ? "" : path;
        for (int i = 0; i <= all.length(); i++) {
            char c = i < all.length() ? all.charAt(i) : separator;
            if (c == '"' && i < all.length()) {
                quoted = !quoted;
            } else if (c == separator && (!quoted || i == all.length())) {
                try {
                    if (!entry.toString().isBlank()) {
                        folders.add(Path.of(entry.toString().strip()));
                    }
                } catch (InvalidPathException ex) {
                    // Not a folder to look in.
                }
                entry.setLength(0);
            } else {
                entry.append(c);
            }
        }
        return folders;
    }

    /** A variable as the process will have it: of the step, or else of the IDE; its name in any case. */
    private static String variable(Map<String, String> environment, String name) {
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return System.getenv(name);
    }

    /**
     * The command line with its program named by the file found for it. A program named with one
     * of {@code extensions} is as it is. One with a folder is looked for there - from
     * {@code directory} when its path is relative -; a bare name in {@code folders}, in their
     * order, and not in {@code directory}: a project is no place to take a program from by its
     * name alone. In a folder the first of {@code extensions} with a file is the one.
     */
    static List<String> resolve(List<String> commandLine, Path directory, List<Path> folders, List<String> extensions) {
        if (commandLine.isEmpty()) {
            return commandLine;
        }
        String program = commandLine.get(0);
        String lower = program.toLowerCase(Locale.ROOT);
        for (String extension : extensions) {
            if (!extension.isBlank() && lower.endsWith(extension.strip().toLowerCase(Locale.ROOT))) {
                return commandLine;
            }
        }
        Path found = null;
        try {
            Path named = Path.of(program);
            if (named.getParent() != null) {
                found = in(directory.resolve(named).getParent(), named.getFileName().toString(), extensions);
            } else {
                for (int i = 0; found == null && i < folders.size(); i++) {
                    found = in(folders.get(i), program, extensions);
                }
            }
        } catch (InvalidPathException ex) {
            // Not the name of a file: as it is.
        }
        if (found == null) {
            return commandLine;
        }
        List<String> resolved = new ArrayList<>(commandLine);
        resolved.set(0, found.toString());
        return List.copyOf(resolved);
    }

    private static Path in(Path folder, String name, List<String> extensions) {
        for (String extension : extensions) {
            if (extension.isBlank()) {
                continue;
            }
            // Written as PATHEXT has it; the disk finds the file whatever the case.
            Path file = folder.resolve(name + extension.strip().toLowerCase(Locale.ROOT));
            if (Files.isRegularFile(file)) {
                return file;
            }
        }
        return null;
    }
}
