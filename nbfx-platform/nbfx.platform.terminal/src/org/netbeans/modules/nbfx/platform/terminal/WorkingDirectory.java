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
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The folder the shell of a terminal is in now, which is not the one it was started in once
 * {@code cd} was typed. There are two ways to know.
 * <p>
 * The shell says: OSC 7, an operating system command with the folder as a {@code file} address
 * and the name of the machine, written with each prompt by a shell set up for it - the
 * convention of Terminal of macOS, taken up by VTE, iTerm2 and others. It is of this machine
 * when it names it, or none: a shell reached over {@code ssh} names another, and its folder is
 * not one here. On Windows the convention is another, OSC 9;9 and a path, of ConEmu and of
 * Windows Terminal; PowerShell keeps a folder of its own that the system knows nothing of, so
 * that there the shell saying it is the only way.
 * <p>
 * Or the system is asked for the working directory of the process, for a shell that says
 * nothing: the link {@code /proc/<pid>/cwd} of Linux, {@code lsof} on macOS, and on Windows
 * the memory of the process ({@link WindowsProcess}). The second starts a program, and so
 * none of it is for the JavaFX thread.
 */
final class WorkingDirectory {

    private static final Logger LOG = Logger.getLogger(WorkingDirectory.class.getName());
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final String LSOF = "/usr/sbin/lsof";
    /** The name of this machine, once known: asking for it may take the time of a lookup. */
    private static volatile String localHost = "";

    static {
        Thread asking = new Thread(() -> {
            try {
                localHost = InetAddress.getLocalHost().getHostName();
            } catch (IOException | RuntimeException ex) {
                LOG.log(Level.FINE, "No name for this machine", ex);
            }
        }, "nbfx-terminal-hostname");
        asking.setDaemon(true);
        asking.start();
    }

    private WorkingDirectory() {
    }

    /**
     * The folder an OSC 7 names, or {@code null}: when it is no {@code file} address, names
     * another machine, or what it names is no folder here.
     *
     * @param reported what followed {@code OSC 7 ;}
     */
    static Path reported(String reported) {
        return reported(reported, localHost);
    }

    static Path reported(String reported, String localHost) {
        if (reported == null || reported.isBlank()) {
            return null;
        }
        try {
            if (WINDOWS && reported.strip().matches("[A-Za-z]:[\\\\/].*")) {
                // A path of Windows, as OSC 9;9 has it: no machine is named.
                Path directory = Path.of(reported.strip());
                return Files.isDirectory(directory) ? directory.normalize() : null;
            }
            URI uri = new URI(reported.strip());
            if (!"file".equalsIgnoreCase(uri.getScheme()) || uri.getPath() == null || uri.getPath().isEmpty()) {
                return null;
            }
            if (!isLocal(uri.getHost(), localHost)) {
                return null;
            }
            Path directory = local(uri.getPath());
            return directory.isAbsolute() && Files.isDirectory(directory) ? directory.normalize() : null;
        } catch (URISyntaxException | InvalidPathException ex) {
            return null;
        }
    }

    /**
     * The path of a {@code file} address as one of this system: a drive of Windows is written
     * after a slash there, {@code /C:/folder}.
     *
     * @throws InvalidPathException when it is none
     */
    static Path local(String path) {
        return Path.of(WINDOWS && path.matches("/[A-Za-z]:.*") ? path.substring(1) : path);
    }

    /** Whether {@code host} is this machine: not named, {@code localhost}, or its name, whole or up to the first dot. */
    private static boolean isLocal(String host, String localHost) {
        if (host == null || host.isEmpty() || host.equalsIgnoreCase("localhost")) {
            return true;
        }
        if (localHost == null || localHost.isEmpty()) {
            return false;
        }
        return shortName(host).equals(shortName(localHost));
    }

    private static String shortName(String host) {
        String name = host.toLowerCase(Locale.ROOT);
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /**
     * The working directory of the process {@code pid}, as the system has it, or {@code null}
     * when it cannot tell: the process is gone, or is not one of the user. Not for the JavaFX
     * thread.
     */
    static Path of(long pid) {
        if (pid <= 0) {
            return null;
        }
        if (WINDOWS) {
            return WindowsProcess.workingDirectory(pid);
        }
        try {
            Path link = Path.of("/proc", Long.toString(pid), "cwd");
            if (Files.isSymbolicLink(link)) {
                Path directory = Files.readSymbolicLink(link);
                return Files.isDirectory(directory) ? directory : null;
            }
            if (!Files.isExecutable(Path.of(LSOF))) {
                return null;
            }
            // Of that process (-p) and (-a) its working directory (-d cwd) only, a field to a line (-F).
            Process asked = new ProcessBuilder(LSOF, "-a", "-p", Long.toString(pid), "-d", "cwd", "-Fn")
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            asked.getOutputStream().close();
            String answer = new String(asked.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!asked.waitFor(2, TimeUnit.SECONDS)) {
                asked.destroyForcibly();
                return null;
            }
            for (String line : answer.split("\n")) {
                if (line.startsWith("n/")) {
                    Path directory = Path.of(line.substring(1));
                    return Files.isDirectory(directory) ? directory : null;
                }
            }
            return null;
        } catch (IOException | RuntimeException ex) {
            LOG.log(Level.FINE, "No working directory for " + pid, ex);
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
