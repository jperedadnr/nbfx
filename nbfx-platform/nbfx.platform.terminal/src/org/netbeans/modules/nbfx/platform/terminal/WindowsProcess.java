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

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/**
 * The working directory of another process on Windows, which has no function to ask for it:
 * it is read from the memory of the process, where Windows keeps it. The process tells where
 * its environment block is ({@code NtQueryInformationProcess}, the PEB); the block has the
 * address of the parameters the process was started with, kept up to date since
 * ({@code RTL_USER_PROCESS_PARAMETERS}); and those have the current directory, as a counted
 * string of 16-bit characters. The offsets are those of a 64-bit Windows, which have not
 * changed since there is one; they are in no header meant for programs, and are what the tools
 * that show the folder of a process read. A process of another user, or a 32-bit one, tells
 * nothing.
 * <p>
 * Called through the foreign function API of the JDK, as the pseudo-console is.
 */
final class WindowsProcess {

    private static final Logger LOG = Logger.getLogger(WindowsProcess.class.getName());
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    private static final int PROCESS_VM_READ = 0x0010;
    private static final int PROCESS_QUERY_INFORMATION = 0x0400;
    /** {@code PROCESS_BASIC_INFORMATION}: 48 bytes, the address of the PEB second. */
    private static final long BASIC_INFORMATION_SIZE = 48;
    private static final long BASIC_INFORMATION_PEB = 8;
    /** In the PEB: the address of the parameters of the process. */
    private static final long PEB_PARAMETERS = 0x20;
    /** In the parameters: the current directory, a {@code UNICODE_STRING} - its length in bytes, and at 8 its address. */
    private static final long PARAMETERS_DIRECTORY = 0x38;
    /** The longest path Windows has, in bytes. */
    private static final int LONGEST = 2 * 32767;

    private static final MethodHandle OPEN_PROCESS;
    private static final MethodHandle CLOSE_HANDLE;
    private static final MethodHandle READ_PROCESS_MEMORY;
    private static final MethodHandle QUERY_INFORMATION_PROCESS;
    private static final boolean AVAILABLE;

    static {
        MethodHandle[] h = new MethodHandle[4];
        boolean available = false;
        if (WINDOWS && ADDRESS.byteSize() == 8) {
            try {
                Linker linker = Linker.nativeLinker();
                SymbolLookup kernel = library("kernel32");
                SymbolLookup nt = library("ntdll");
                h[0] = find(linker, kernel, "OpenProcess", FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT));
                h[1] = find(linker, kernel, "CloseHandle", FunctionDescriptor.of(JAVA_INT, ADDRESS));
                h[2] = find(linker, kernel, "ReadProcessMemory",
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS, JAVA_LONG, ADDRESS));
                h[3] = find(linker, nt, "NtQueryInformationProcess",
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
                available = h[0] != null && h[1] != null && h[2] != null && h[3] != null;
            } catch (RuntimeException | LinkageError ex) {
                available = false;
            }
        }
        OPEN_PROCESS = h[0];
        CLOSE_HANDLE = h[1];
        READ_PROCESS_MEMORY = h[2];
        QUERY_INFORMATION_PROCESS = h[3];
        AVAILABLE = available;
    }

    private WindowsProcess() {
    }

    @SuppressWarnings("restricted")
    private static SymbolLookup library(String name) {
        return SymbolLookup.libraryLookup(name, Arena.global());
    }

    @SuppressWarnings("restricted")
    private static MethodHandle find(Linker linker, SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
        Optional<MemorySegment> symbol = lookup.find(name);
        return symbol.isEmpty() ? null : linker.downcallHandle(symbol.get(), descriptor);
    }

    /** The working directory of the process {@code pid}, or {@code null} when it does not tell. */
    static Path workingDirectory(long pid) {
        if (!AVAILABLE || pid <= 0) {
            return null;
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment process = (MemorySegment) OPEN_PROCESS.invoke(PROCESS_QUERY_INFORMATION | PROCESS_VM_READ, 0, (int) pid);
            if (MemorySegment.NULL.equals(process)) {
                return null;
            }
            try {
                MemorySegment basic = arena.allocate(BASIC_INFORMATION_SIZE, 8);
                if ((int) QUERY_INFORMATION_PROCESS.invoke(process, 0, basic, (int) BASIC_INFORMATION_SIZE, MemorySegment.NULL) != 0) {
                    return null;
                }
                long peb = basic.get(JAVA_LONG, BASIC_INFORMATION_PEB);
                MemorySegment address = arena.allocate(JAVA_LONG);
                if (peb == 0 || !read(process, peb + PEB_PARAMETERS, address)) {
                    return null;
                }
                long parameters = address.get(JAVA_LONG, 0);
                MemorySegment string = arena.allocate(16, 8);
                if (parameters == 0 || !read(process, parameters + PARAMETERS_DIRECTORY, string)) {
                    return null;
                }
                int length = Short.toUnsignedInt(string.get(JAVA_SHORT, 0));
                long text = string.get(JAVA_LONG, 8);
                if (length == 0 || length > LONGEST || length % 2 != 0 || text == 0) {
                    return null;
                }
                MemorySegment characters = arena.allocate(length);
                if (!read(process, text, characters)) {
                    return null;
                }
                String directory = new String(characters.toArray(java.lang.foreign.ValueLayout.JAVA_BYTE), StandardCharsets.UTF_16LE);
                Path path = Path.of(directory);
                return Files.isDirectory(path) ? path.normalize() : null;
            } finally {
                CLOSE_HANDLE.invoke(process);
            }
        } catch (InvalidPathException ex) {
            return null;
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "No working directory for " + pid, ex);
            return null;
        }
    }

    /** Fills {@code into} from the memory of {@code process} at {@code address}; whether all of it was read. */
    private static boolean read(MemorySegment process, long address, MemorySegment into) throws Throwable {
        return (int) READ_PROCESS_MEMORY.invoke(process, address, into, into.byteSize(), MemorySegment.NULL) != 0;
    }
}
