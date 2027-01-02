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
package org.netbeans.modules.nbfx.platform.execution;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout.PathElement;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;
import java.util.Locale;
import java.util.Optional;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/**
 * The functions of the C library of a POSIX system that a pseudo-terminal needs, called through
 * the foreign function API of the JDK: no native library of ours, and no helper program. The
 * numbers are those of the headers of macOS and of Linux, which differ; on any other system
 * there is {@linkplain #AVAILABLE none} of this.
 * <p>
 * A function that reports its failure in {@code errno} takes a segment of {@link #ERRNO} first,
 * read with {@link #errno}: the JDK may call the C library itself between our call and a later
 * read of the variable.
 */
final class Posix {

    private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    static final boolean MAC = OS.contains("mac");
    static final boolean LINUX = OS.contains("linux");

    static final int O_RDWR = 2;
    static final int O_NOCTTY = MAC ? 0x20000 : 0x100;
    static final int O_NONBLOCK = MAC ? 0x4 : 0x800;
    /** Linux alone: closed in a process started from this one. On macOS the spawn closes all by {@link #SPAWN_CLOEXEC_DEFAULT}. */
    static final int O_CLOEXEC = MAC ? 0 : 0x80000;
    static final int F_SETFL = 4;
    static final long TIOCSWINSZ = MAC ? 0x80087467L : 0x5414L;

    static final short SPAWN_SETSIGDEF = 0x04;
    static final short SPAWN_SETSIGMASK = 0x08;
    static final short SPAWN_SETSID = (short) (MAC ? 0x0400 : 0x80);
    /** macOS alone: the child has no file of this process but those its file actions give it. */
    static final short SPAWN_CLOEXEC_DEFAULT = (short) (MAC ? 0x4000 : 0);

    static final short POLLIN = 0x1;
    static final short POLLOUT = 0x4;

    static final int EINTR = 4;
    static final int EAGAIN = MAC ? 35 : 11;

    /** More than the largest of the structures the functions below fill: 336 bytes for the attributes of a spawn on Linux. */
    static final long OPAQUE = 1024;

    static final StructLayout ERRNO = Linker.Option.captureStateLayout();
    private static final VarHandle ERRNO_VALUE = ERRNO.varHandle(PathElement.groupElement("errno"));

    static final MethodHandle POSIX_OPENPT;
    static final MethodHandle GRANTPT;
    static final MethodHandle UNLOCKPT;
    static final MethodHandle PTSNAME;
    static final MethodHandle OPEN;
    static final MethodHandle FCNTL;
    static final MethodHandle IOCTL;
    static final MethodHandle CLOSE;
    static final MethodHandle READ;
    static final MethodHandle WRITE;
    static final MethodHandle POLL;
    static final MethodHandle WAITPID;
    static final MethodHandle SIGEMPTYSET;
    static final MethodHandle SIGFILLSET;
    static final MethodHandle ACTIONS_INIT;
    static final MethodHandle ACTIONS_DESTROY;
    static final MethodHandle ACTIONS_ADDOPEN;
    static final MethodHandle ACTIONS_ADDDUP2;
    /** Not in every C library: {@code null} where it is not. */
    static final MethodHandle ACTIONS_ADDCHDIR;
    /** Not in every C library, and not needed on macOS: {@code null} where it is not. */
    static final MethodHandle ACTIONS_ADDCLOSEFROM;
    static final MethodHandle ATTR_INIT;
    static final MethodHandle ATTR_DESTROY;
    static final MethodHandle ATTR_SETFLAGS;
    static final MethodHandle ATTR_SETSIGDEFAULT;
    static final MethodHandle ATTR_SETSIGMASK;
    static final MethodHandle SPAWNP;

    /** Whether this system has all of the above: macOS or Linux, with a C library that has every function. */
    static final boolean AVAILABLE;

    static {
        MethodHandle[] h = new MethodHandle[26];
        boolean available = false;
        if (MAC || LINUX) {
            try {
                Linker linker = Linker.nativeLinker();
                SymbolLookup c = linker.defaultLookup();
                Linker.Option errno = Linker.Option.captureCallState("errno");
                // The mode of a file is 16 bits on macOS and 32 on Linux.
                FunctionDescriptor addOpen = MAC
                        ? FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_SHORT)
                        : FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT);
                h[0] = find(linker, c, "posix_openpt", FunctionDescriptor.of(JAVA_INT, JAVA_INT), errno);
                h[1] = find(linker, c, "grantpt", FunctionDescriptor.of(JAVA_INT, JAVA_INT), errno);
                h[2] = find(linker, c, "unlockpt", FunctionDescriptor.of(JAVA_INT, JAVA_INT), errno);
                h[3] = find(linker, c, "ptsname", FunctionDescriptor.of(ADDRESS, JAVA_INT));
                // The third argument on is variable: it is passed otherwise than a fixed one on some processors.
                h[4] = find(linker, c, "fcntl", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
                        Linker.Option.firstVariadicArg(2));
                h[5] = find(linker, c, "ioctl", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_LONG, ADDRESS),
                        Linker.Option.firstVariadicArg(2));
                h[6] = find(linker, c, "close", FunctionDescriptor.of(JAVA_INT, JAVA_INT));
                h[7] = find(linker, c, "read", FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG), errno);
                h[8] = find(linker, c, "write", FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG), errno);
                h[9] = find(linker, c, "poll", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, JAVA_INT), errno);
                h[10] = find(linker, c, "waitpid", FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT), errno);
                h[11] = find(linker, c, "sigemptyset", FunctionDescriptor.of(JAVA_INT, ADDRESS));
                h[12] = find(linker, c, "sigfillset", FunctionDescriptor.of(JAVA_INT, ADDRESS));
                h[13] = find(linker, c, "posix_spawn_file_actions_init", FunctionDescriptor.of(JAVA_INT, ADDRESS));
                h[14] = find(linker, c, "posix_spawn_file_actions_destroy", FunctionDescriptor.of(JAVA_INT, ADDRESS));
                h[15] = find(linker, c, "posix_spawn_file_actions_addopen", addOpen);
                h[16] = find(linker, c, "posix_spawn_file_actions_adddup2",
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT));
                h[17] = find(linker, c, "posix_spawnattr_init", FunctionDescriptor.of(JAVA_INT, ADDRESS));
                h[18] = find(linker, c, "posix_spawnattr_destroy", FunctionDescriptor.of(JAVA_INT, ADDRESS));
                h[19] = find(linker, c, "posix_spawnattr_setflags", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_SHORT));
                h[20] = find(linker, c, "posix_spawnattr_setsigdefault", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
                h[21] = find(linker, c, "posix_spawnattr_setsigmask", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
                h[22] = find(linker, c, "posix_spawnp",
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
                h[25] = find(linker, c, "open", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT),
                        errno, Linker.Option.firstVariadicArg(2));
                available = h[25] != null;
                for (int i = 0; i <= 22; i++) {
                    available &= h[i] != null;
                }
                h[23] = find(linker, c, "posix_spawn_file_actions_addchdir_np", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
                h[24] = MAC ? null : find(linker, c, "posix_spawn_file_actions_addclosefrom_np",
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
            } catch (RuntimeException | LinkageError ex) {
                // No foreign functions here, or not allowed: no pseudo-terminal.
                available = false;
            }
        }
        POSIX_OPENPT = h[0];
        GRANTPT = h[1];
        UNLOCKPT = h[2];
        PTSNAME = h[3];
        OPEN = h[25];
        FCNTL = h[4];
        IOCTL = h[5];
        CLOSE = h[6];
        READ = h[7];
        WRITE = h[8];
        POLL = h[9];
        WAITPID = h[10];
        SIGEMPTYSET = h[11];
        SIGFILLSET = h[12];
        ACTIONS_INIT = h[13];
        ACTIONS_DESTROY = h[14];
        ACTIONS_ADDOPEN = h[15];
        ACTIONS_ADDDUP2 = h[16];
        ATTR_INIT = h[17];
        ATTR_DESTROY = h[18];
        ATTR_SETFLAGS = h[19];
        ATTR_SETSIGDEFAULT = h[20];
        ATTR_SETSIGMASK = h[21];
        SPAWNP = h[22];
        ACTIONS_ADDCHDIR = h[23];
        ACTIONS_ADDCLOSEFROM = h[24];
        AVAILABLE = available;
    }

    private Posix() {
    }

    @SuppressWarnings("restricted")
    private static MethodHandle find(Linker linker, SymbolLookup lookup, String name, FunctionDescriptor descriptor,
            Linker.Option... options) {
        Optional<MemorySegment> symbol = lookup.find(name);
        return symbol.isEmpty() ? null : linker.downcallHandle(symbol.get(), descriptor, options);
    }

    /** A segment for the {@code errno} of the calls that capture it. */
    static MemorySegment errnoIn(Arena arena) {
        return arena.allocate(ERRNO);
    }

    /** The {@code errno} of the last call given {@code captured}. */
    static int errno(MemorySegment captured) {
        return (int) ERRNO_VALUE.get(captured, 0L);
    }
}
