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

import java.io.IOException;
import java.util.Objects;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionOutput;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.openide.util.lookup.ServiceProvider;

/**
 * The execution service of the platform: a process of the system for each descriptor, with
 * pipes for its streams, or on a pseudo-terminal of its own where the system has them.
 */
@ServiceProvider(service = ExecutionService.class)
public final class ProcessExecutionService implements ExecutionService {

    @Override
    public ExecutionHandle start(ExecutionDescriptor descriptor, ExecutionOutput output) throws IOException {
        Objects.requireNonNull(output, "output");
        if (descriptor.isPty()) {
            return ConPty.WINDOWS ? ConPtyExecution.start(descriptor, output) : PtyExecution.start(descriptor, output);
        }
        ProcessBuilder builder = new ProcessBuilder(descriptor.commandLine())
                .directory(descriptor.directory().toFile())
                .redirectErrorStream(descriptor.errorsMerged());
        builder.environment().putAll(descriptor.environment());
        return new ProcessExecution(builder.start(), output, descriptor.errorsMerged());
    }

    /** On macOS and Linux, through the C library of the system; on Windows, through its pseudo-console. */
    @Override
    public boolean isPtySupported() {
        return ConPty.WINDOWS ? ConPty.AVAILABLE : Posix.AVAILABLE;
    }
}
