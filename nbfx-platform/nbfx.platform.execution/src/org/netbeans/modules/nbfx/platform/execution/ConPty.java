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
import java.lang.foreign.MemoryLayout;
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
 * The functions of Windows that a pseudo-terminal needs - its pseudo-console, "ConPTY", of
 * Windows 10 version 1809 and later -, called through the foreign function API of the JDK as
 * those of {@link Posix} are: no native library of ours, and no helper program. They are all of
 * {@code kernel32}; on a Windows without {@code CreatePseudoConsole}, and on any other system,
 * there is {@linkplain #AVAILABLE none} of this.
 * <p>
 * The sizes and the offsets below are those of a 64-bit Windows, on x64 and on ARM64 alike; a
 * 32-bit one has no pseudo-terminal here.
 * <p>
 * A function that reports its failure with {@code GetLastError} takes a segment of
 * {@link #ERROR} first, read with {@link #error}.
 */
final class ConPty {

    static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    /** {@code COORD}: the columns and the rows of a console, passed by value. */
    static final StructLayout COORD = MemoryLayout.structLayout(JAVA_SHORT.withName("x"), JAVA_SHORT.withName("y"));

    /** {@code STARTUPINFOEXW}: a {@code STARTUPINFOW} of 104 bytes and the address of an attribute list. */
    static final long STARTUPINFOEX_SIZE = 112;
    static final long STARTUPINFO_FLAGS = 60;
    static final long STARTUPINFOEX_ATTRIBUTES = 104;
    /** {@code PROCESS_INFORMATION}: the handles of the process and of its thread, and their identifiers. */
    static final long PROCESS_INFORMATION_SIZE = 24;
    static final long PROCESS_INFORMATION_THREAD = 8;
    static final long PROCESS_INFORMATION_PID = 16;

    static final int STARTF_USESTDHANDLES = 0x100;
    static final int EXTENDED_STARTUPINFO_PRESENT = 0x00080000;
    static final int CREATE_UNICODE_ENVIRONMENT = 0x00000400;
    static final long PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE = 0x00020016L;
    static final int INFINITE = 0xFFFFFFFF;
    static final int ERROR_FILE_NOT_FOUND = 2;
    static final int ERROR_PATH_NOT_FOUND = 3;

    static final StructLayout ERROR;
    private static final VarHandle ERROR_VALUE;

    static final MethodHandle CREATE_PIPE;
    static final MethodHandle CREATE_PSEUDO_CONSOLE;
    static final MethodHandle RESIZE_PSEUDO_CONSOLE;
    static final MethodHandle CLOSE_PSEUDO_CONSOLE;
    static final MethodHandle INITIALIZE_ATTRIBUTE_LIST;
    static final MethodHandle UPDATE_ATTRIBUTE;
    static final MethodHandle DELETE_ATTRIBUTE_LIST;
    static final MethodHandle CREATE_PROCESS;
    static final MethodHandle READ_FILE;
    static final MethodHandle WRITE_FILE;
    static final MethodHandle CLOSE_HANDLE;
    static final MethodHandle WAIT_FOR_SINGLE_OBJECT;
    static final MethodHandle GET_EXIT_CODE_PROCESS;
    static final MethodHandle SET_CONSOLE_CTRL_HANDLER;

    /** Whether this system has all of the above: a 64-bit Windows with pseudo-consoles. */
    static final boolean AVAILABLE;

    static {
        MethodHandle[] h = new MethodHandle[14];
        boolean available = false;
        StructLayout error = null;
        VarHandle errorValue = null;
        if (WINDOWS && ADDRESS.byteSize() == 8) {
            try {
                Linker linker = Linker.nativeLinker();
                SymbolLookup k = kernel32();
                Linker.Option lastError = Linker.Option.captureCallState("GetLastError");
                error = Linker.Option.captureStateLayout();
                errorValue = error.varHandle(PathElement.groupElement("GetLastError"));
                h[0] = find(linker, k, "CreatePipe", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT), lastError);
                h[1] = find(linker, k, "CreatePseudoConsole", FunctionDescriptor.of(JAVA_INT, COORD, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
                h[2] = find(linker, k, "ResizePseudoConsole", FunctionDescriptor.of(JAVA_INT, ADDRESS, COORD));
                h[3] = find(linker, k, "ClosePseudoConsole", FunctionDescriptor.ofVoid(ADDRESS));
                h[4] = find(linker, k, "InitializeProcThreadAttributeList",
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS), lastError);
                h[5] = find(linker, k, "UpdateProcThreadAttribute",
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS), lastError);
                h[6] = find(linker, k, "DeleteProcThreadAttributeList", FunctionDescriptor.ofVoid(ADDRESS));
                h[7] = find(linker, k, "CreateProcessW", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS,
                        JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS), lastError);
                h[8] = find(linker, k, "ReadFile", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS), lastError);
                h[9] = find(linker, k, "WriteFile", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS), lastError);
                h[10] = find(linker, k, "CloseHandle", FunctionDescriptor.of(JAVA_INT, ADDRESS));
                h[11] = find(linker, k, "WaitForSingleObject", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
                h[12] = find(linker, k, "GetExitCodeProcess", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS), lastError);
                h[13] = find(linker, k, "SetConsoleCtrlHandler", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
                available = true;
                for (MethodHandle handle : h) {
                    available &= handle != null;
                }
            } catch (RuntimeException | LinkageError ex) {
                // No foreign functions here, or not allowed: no pseudo-terminal.
                available = false;
            }
        }
        ERROR = error;
        ERROR_VALUE = errorValue;
        CREATE_PIPE = h[0];
        CREATE_PSEUDO_CONSOLE = h[1];
        RESIZE_PSEUDO_CONSOLE = h[2];
        CLOSE_PSEUDO_CONSOLE = h[3];
        INITIALIZE_ATTRIBUTE_LIST = h[4];
        UPDATE_ATTRIBUTE = h[5];
        DELETE_ATTRIBUTE_LIST = h[6];
        CREATE_PROCESS = h[7];
        READ_FILE = h[8];
        WRITE_FILE = h[9];
        CLOSE_HANDLE = h[10];
        WAIT_FOR_SINGLE_OBJECT = h[11];
        GET_EXIT_CODE_PROCESS = h[12];
        SET_CONSOLE_CTRL_HANDLER = h[13];
        AVAILABLE = available;
    }

    private ConPty() {
    }

    @SuppressWarnings("restricted")
    private static SymbolLookup kernel32() {
        return SymbolLookup.libraryLookup("kernel32", Arena.global());
    }

    @SuppressWarnings("restricted")
    private static MethodHandle find(Linker linker, SymbolLookup lookup, String name, FunctionDescriptor descriptor,
            Linker.Option... options) {
        Optional<MemorySegment> symbol = lookup.find(name);
        return symbol.isEmpty() ? null : linker.downcallHandle(symbol.get(), descriptor, options);
    }

    /** A segment for the error of the calls that capture it. */
    static MemorySegment errorIn(Arena arena) {
        return arena.allocate(ERROR);
    }

    /** The {@code GetLastError} of the last call given {@code captured}. */
    static int error(MemorySegment captured) {
        return (int) ERROR_VALUE.get(captured, 0L);
    }

    /** A {@code COORD} of {@code columns} by {@code rows}, each at least 1 and no more than a console can have. */
    static MemorySegment size(Arena arena, int columns, int rows) {
        MemorySegment size = arena.allocate(COORD);
        size.set(JAVA_SHORT, 0, (short) Math.max(1, Math.min(columns, Short.MAX_VALUE)));
        size.set(JAVA_SHORT, 2, (short) Math.max(1, Math.min(rows, Short.MAX_VALUE)));
        return size;
    }
}
