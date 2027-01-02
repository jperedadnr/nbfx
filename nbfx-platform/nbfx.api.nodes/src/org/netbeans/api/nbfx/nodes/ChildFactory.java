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
package org.netbeans.api.nbfx.nodes;

import org.netbeans.api.nbfx.resources.ResourceRef;

/**
 * Creates the children of one {@link NodeModel}. A factory is deliberately a functional seam: it
 * receives the parent node and returns the child model to show. Use
 * {@link SimpleNodeModel#withFactory(String, String, ResourceRef, ChildFactory, org.openide.util.Lookup)}
 * to obtain a node whose {@link NodeModel#children()} realizes the factory lazily. A renderer may
 * ask for the children of visible nodes to decide whether they have children, so factory calls
 * should be cheap and non-blocking.
 *
 * @since 1.1
 */
@FunctionalInterface
public interface ChildFactory {

    /**
     * Creates the child model for {@code parent}.
     *
     * @param parent the parent node, never {@code null}
     * @return the child model, never {@code null}; a null result is rejected
     */
    ChildrenModel create(NodeModel parent);
}
