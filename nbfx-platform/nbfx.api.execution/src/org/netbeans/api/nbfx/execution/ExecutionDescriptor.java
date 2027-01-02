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
package org.netbeans.api.nbfx.execution;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What to run as a process: its command line, where, and what it finds in its environment on
 * top of the application's own. A descriptor does not change: each {@code with} method gives
 * another one.
 *
 * @since 1.0
 */
public final class ExecutionDescriptor {

    private final List<String> commandLine;
    private final Path directory;
    private final Map<String, String> environment;
    private final boolean errorsMerged;
    /** The columns of the terminal the process runs on, or 0 for a process on pipes. */
    private final int columns;
    private final int rows;

    private ExecutionDescriptor(List<String> commandLine, Path directory, Map<String, String> environment,
            boolean errorsMerged, int columns, int rows) {
        this.commandLine = commandLine;
        this.directory = directory;
        this.environment = environment;
        this.errorsMerged = errorsMerged;
        this.columns = columns;
        this.rows = rows;
    }

    /**
     * A process with the environment of the application, its error stream read apart from its
     * output stream.
     *
     * @param commandLine the executable and its arguments; not empty
     * @param directory   the working directory of the process
     * @throws IllegalArgumentException when {@code commandLine} is empty
     */
    public static ExecutionDescriptor of(List<String> commandLine, Path directory) {
        List<String> command = List.copyOf(commandLine);
        if (command.isEmpty()) {
            throw new IllegalArgumentException("no command");
        }
        return new ExecutionDescriptor(command, Objects.requireNonNull(directory, "directory"), Map.of(), false, 0, 0);
    }

    /** The executable and its arguments. */
    public List<String> commandLine() {
        return commandLine;
    }

    /** The working directory of the process. */
    public Path directory() {
        return directory;
    }

    /** The environment variables set for the process, by name, on top of those of the application. */
    public Map<String, String> environment() {
        return environment;
    }

    /**
     * Whether the process writes its errors to its output stream: they are then read with the
     * rest of its output, in the order written, and nothing comes as an error. A process on a
     * {@linkplain #isPty() pseudo-terminal} always does: a terminal is one stream.
     */
    public boolean errorsMerged() {
        return errorsMerged || isPty();
    }

    /**
     * Whether the process runs on a pseudo-terminal, as a program started in a terminal does,
     * and not on pipes: it finds a terminal for its input and its output, which it may ask
     * the size of, draw on with escape sequences and read a key at a time.
     *
     * @since 1.1
     */
    public boolean isPty() {
        return columns > 0;
    }

    /**
     * The columns of the pseudo-terminal as the process starts, or 0 for a process on pipes.
     *
     * @since 1.1
     */
    public int ptyColumns() {
        return columns;
    }

    /**
     * The rows of the pseudo-terminal as the process starts, or 0 for a process on pipes.
     *
     * @since 1.1
     */
    public int ptyRows() {
        return rows;
    }

    /** This process, with {@code environment} as the variables set on top of those of the application. */
    public ExecutionDescriptor withEnvironment(Map<String, String> environment) {
        return new ExecutionDescriptor(commandLine, directory, Map.copyOf(environment), errorsMerged, columns, rows);
    }

    /** This process, with its errors {@linkplain #errorsMerged() written to its output stream} or not. */
    public ExecutionDescriptor withErrorsMerged(boolean errorsMerged) {
        return new ExecutionDescriptor(commandLine, directory, environment, errorsMerged, columns, rows);
    }

    /**
     * This process, on a {@linkplain #isPty() pseudo-terminal} of {@code columns} by
     * {@code rows} characters. Only a service that {@linkplain ExecutionService#isPtySupported()
     * has pseudo-terminals} starts it. Its output is given as it is written and not a line at
     * a time, see {@link ExecutionOutput}; unless {@code TERM} is among the
     * {@linkplain #environment() variables set}, the process finds {@code xterm-256color} there.
     *
     * @throws IllegalArgumentException when {@code columns} or {@code rows} is not positive
     * @since 1.1
     */
    public ExecutionDescriptor withPty(int columns, int rows) {
        if (columns <= 0 || rows <= 0) {
            throw new IllegalArgumentException("a terminal of " + columns + " by " + rows);
        }
        return new ExecutionDescriptor(commandLine, directory, environment, errorsMerged, columns, rows);
    }

    /**
     * This process, on pipes: not on a pseudo-terminal.
     *
     * @since 1.1
     */
    public ExecutionDescriptor withoutPty() {
        return new ExecutionDescriptor(commandLine, directory, environment, errorsMerged, 0, 0);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ExecutionDescriptor that && commandLine.equals(that.commandLine)
                && directory.equals(that.directory) && environment.equals(that.environment)
                && errorsMerged == that.errorsMerged && columns == that.columns && rows == that.rows;
    }

    @Override
    public int hashCode() {
        return Objects.hash(commandLine, directory, environment, errorsMerged, columns, rows);
    }

    @Override
    public String toString() {
        return String.join(" ", commandLine) + " [" + directory + "]";
    }
}
