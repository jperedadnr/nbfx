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
package org.netbeans.api.nbfx.multiview;

import java.util.List;
import javafx.scene.Node;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.netbeans.api.nbfx.layer.LayerPaths;
import org.netbeans.spi.nbfx.multiview.MultiViewDescription;
import org.netbeans.spi.nbfx.multiview.MultiViewElement;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Verifies the registry of the elements of an editor tab, read from a layer. */
public class MultiViewsTest {

    private ClassLoader previous;

    @Before
    public void useTestClassLoader() {
        previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
    }

    @After
    public void restoreClassLoader() throws Exception {
        Thread.currentThread().setContextClassLoader(previous);
        FileObject registered = FileUtil.getConfigFile(LayerPaths.MULTIVIEWS);
        if (registered != null) {
            registered.delete();
        }
    }

    @Test
    public void ordersTheElementsOfATypeAndOfEveryTypeByPosition() throws Exception {
        FileObject root = root();
        entry(root, "", "history", WithContext.class, "History", 1000);
        entry(root, "text/x-java", "source", Plain.class, "Source", 100);
        entry(root, "text/x-java", "design", Plain.class, "Design", 500);
        entry(root, "text/css", "preview", Plain.class, "Preview", 200);

        assertEquals(List.of("source", "design", "history"), ids(MultiViews.read(root, "text/x-java")));
        assertEquals(List.of("preview", "history"), ids(MultiViews.read(root, "text/css")));
        assertEquals(List.of("history"), ids(MultiViews.read(root, "text/plain")));
        assertEquals(List.of("history"), ids(MultiViews.read(root, "")));
    }

    @Test
    public void aTypeWithASuffixHasTheElementsOfItsBase() throws Exception {
        FileObject root = root();
        entry(root, "", "history", Plain.class, "History", 1000);
        entry(root, "text/xml", "tree", Plain.class, "Tree", 300);
        entry(root, "text/x-fxml+xml", "visual", Plain.class, "Visual", 200);

        assertEquals(List.of("visual", "tree", "history"), ids(MultiViews.read(root, "text/x-fxml+xml")));
        assertEquals(List.of("tree", "history"), ids(MultiViews.read(root, "text/xml")));
        assertEquals(List.of("text/x-fxml+xml", "text/xml", ""), MultiViews.inherited("text/x-fxml+xml"));
        assertEquals(List.of("text/x-java", ""), MultiViews.inherited("text/x-java"));
        assertEquals(List.of(""), MultiViews.inherited(""));
    }

    @Test
    public void anElementRegisteredTwiceIsGivenOnceAsItsNearestTypeHasIt() throws Exception {
        FileObject root = root();
        entry(root, "", "history", Plain.class, "History", 1000);
        entry(root, "text/x-java", "history", WithContext.class, "Java History", 50);
        entry(root, "text/x-java", "source", Plain.class, "Source", 100);

        List<MultiViewDescription> java = MultiViews.read(root, "text/x-java");

        assertEquals(List.of("history", "source"), ids(java));
        assertEquals("Java History", java.get(0).getDisplayName());
    }

    @Test
    public void describesWithoutCreatingAndCreatesWithTheContextOfTheTab() throws Exception {
        FileObject root = root();
        FileObject history = entry(root, "", "history", WithContext.class, "History", 10);
        history.setAttribute("iconBase", "org/example/history.png");
        entry(root, "", "source", Plain.class, "Source", 5);
        WithContext.created = 0;

        List<MultiViewDescription> descriptions = MultiViews.read(root, "text/plain");

        assertEquals(0, WithContext.created);
        MultiViewDescription described = descriptions.get(1);
        assertEquals("history", described.getId());
        assertEquals("History", described.getDisplayName());
        assertEquals("org/example/history.png", described.getIconBase());
        assertEquals("", descriptions.get(0).getIconBase());

        Lookup context = Lookups.fixed("the file");
        MultiViewElement first = described.createElement(context);
        MultiViewElement second = described.createElement(context);

        assertTrue(first instanceof WithContext);
        assertSame(context, ((WithContext) first).context);
        assertNotSame("an element for each tab", first, second);
        assertTrue(descriptions.get(0).createElement(context) instanceof Plain);
    }

    @Test
    public void anElementThatCannotBeCreatedIsNone() throws Exception {
        FileObject root = root();
        entry(root, "", "broken", Broken.class, "Broken", 10);
        entry(root, "", "hidden", Hidden.class, "Hidden", 20);
        entry(root, "", "other", String.class, "Not an element", 30);

        List<MultiViewDescription> descriptions = MultiViews.read(root, "");

        assertEquals("what is no element is not described", List.of("broken", "hidden"), ids(descriptions));
        assertNull(descriptions.get(0).createElement(Lookup.EMPTY));
        assertNull(descriptions.get(1).createElement(Lookup.EMPTY));
    }

    @Test
    public void noRegistrationsNoElements() throws Exception {
        assertTrue(MultiViews.read(null, "text/x-java").isEmpty());
        assertTrue(MultiViews.read(root(), "text/x-java").isEmpty());
    }

    @Test
    public void readsTheLayerOnceAndAgainAfterARegistrationChanges() throws Exception {
        FileObject root = FileUtil.createFolder(FileUtil.getConfigRoot(), LayerPaths.MULTIVIEWS);
        entry(root, "", "history", Plain.class, "History", 1000);

        List<MultiViewDescription> first = MultiViews.descriptions("text/x-java");

        assertEquals(List.of("history"), ids(first));
        assertSame("kept until the layer changes", first, MultiViews.descriptions("text/x-java"));

        entry(root, "text/x-java", "source", Plain.class, "Source", 100);

        assertEquals(List.of("source", "history"), ids(MultiViews.descriptions("text/x-java")));
        assertEquals(List.of("history"), ids(MultiViews.descriptions("text/css")));

        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData("notes", "unknown-ext");
        assertNotNull(MultiViews.descriptions(file));
        assertEquals(List.of("history"), ids(MultiViews.descriptions(file)));
    }

    private static List<String> ids(List<MultiViewDescription> descriptions) {
        return descriptions.stream().map(MultiViewDescription::getId).toList();
    }

    private static FileObject root() throws Exception {
        return FileUtil.createFolder(FileUtil.createMemoryFileSystem().getRoot(), LayerPaths.MULTIVIEWS);
    }

    /** An entry as the processor writes it: under the folder of its type, or the root for every type. */
    private static FileObject entry(FileObject root, String mimeType, String id, Class<?> type,
            String displayName, int position) throws Exception {
        FileObject folder = mimeType.isEmpty() ? root : FileUtil.createFolder(root, mimeType);
        FileObject file = folder.createData(id, "instance");
        file.setAttribute("instanceClass", type.getName());
        file.setAttribute("displayName", displayName);
        file.setAttribute("position", position);
        return file;
    }

    /** An element made with nothing. */
    public static class Plain implements MultiViewElement {

        public Plain() {
        }

        @Override
        public Node getNode() {
            return null;
        }
    }

    /** An element made with the context of its tab, which is preferred to the other constructor. */
    public static final class WithContext extends Plain {

        static int created;
        final Lookup context;

        public WithContext() {
            throw new AssertionError("the constructor with the context is the one to use");
        }

        public WithContext(Lookup context) {
            this.context = context;
            created++;
        }
    }

    /** An element whose constructor fails. */
    public static final class Broken extends Plain {

        public Broken(Lookup context) {
            throw new IllegalStateException("cannot be made");
        }
    }

    /** An element with no constructor a tab can call. */
    public static final class Hidden extends Plain {

        Hidden(String unused) {
        }
    }
}
