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

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.nbfx.layer.LayerInstances;
import org.netbeans.api.nbfx.layer.LayerPaths;
import org.netbeans.api.nbfx.layer.LayerRegistration;
import org.netbeans.spi.nbfx.multiview.MultiViewDescription;
import org.netbeans.spi.nbfx.multiview.MultiViewElement;
import org.netbeans.spi.nbfx.multiview.MultiViewElementRegistration;
import org.openide.filesystems.FileAttributeEvent;
import org.openide.filesystems.FileChangeListener;
import org.openide.filesystems.FileEvent;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileRenameEvent;
import org.openide.filesystems.FileStateInvalidException;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

/**
 * The elements registered for the editor tabs of a MIME type: what
 * {@link MultiViewElementRegistration} declared, read from the layer under
 * {@code NbFx/MultiViews}. The nbfx counterpart of NetBeans' {@code MultiViews}, for the editor
 * area that builds a tab.
 * <p>
 * Reading creates no element: a {@link MultiViewDescription} carries the metadata, and makes its
 * element when the tab first shows it. What is read is kept for each MIME type until the
 * registrations change - a module is enabled or disabled - so opening a file does not read the
 * layer again. Safe to call from any thread.
 *
 * @since 1.7
 */
public final class MultiViews {

    private static final Logger LOG = Logger.getLogger(MultiViews.class.getName());

    /** What was read for each MIME type, until the layer changes under {@code NbFx/MultiViews}. */
    private static final Map<String, List<MultiViewDescription>> CACHE = new ConcurrentHashMap<>();
    private static final AtomicBoolean LISTENING = new AtomicBoolean();

    private MultiViews() {
    }

    /**
     * The elements of the tabs of {@code file}: those registered for its MIME type.
     *
     * @param file the file a tab shows
     * @return the descriptions in the order of their buttons, the first being the one a tab opens
     *         with; empty when none is registered
     */
    public static List<MultiViewDescription> descriptions(FileObject file) {
        return descriptions(Objects.requireNonNull(file, "file").getMIMEType());
    }

    /**
     * The elements registered for {@code mimeType}, by position: those of the type itself, those
     * of the type it is a kind of - {@code text/xml} for {@code text/x-fxml+xml} - and those
     * registered for every type. An element registered for more than one of these is given once.
     *
     * @param mimeType a MIME type, or the empty string for the elements of every type alone
     * @return the descriptions in the order of their buttons; empty when none is registered
     */
    public static List<MultiViewDescription> descriptions(String mimeType) {
        Objects.requireNonNull(mimeType, "mimeType");
        if (!listening()) {
            // Not told when the registrations change: read each time.
            return read(FileUtil.getConfigFile(LayerPaths.MULTIVIEWS), mimeType);
        }
        return CACHE.computeIfAbsent(mimeType,
                type -> read(FileUtil.getConfigFile(LayerPaths.MULTIVIEWS), type));
    }

    /**
     * Reads the elements of {@code mimeType} from {@code root}, the {@code NbFx/MultiViews}
     * folder of a layer, or {@code null} for none.
     */
    static List<MultiViewDescription> read(FileObject root, String mimeType) {
        if (root == null) {
            return List.of();
        }
        // The nearest registration of an id wins: of the type itself before that of its base
        // and of every type.
        Map<String, Registered> byId = new LinkedHashMap<>();
        for (String type : inherited(mimeType)) {
            FileObject folder = type.isEmpty() ? root : root.getFileObject(type);
            if (folder == null || !folder.isFolder()) {
                continue;
            }
            for (LayerRegistration<MultiViewElement> registration
                    : LayerInstances.registrations(folder, MultiViewElement.class)) {
                byId.putIfAbsent(registration.id(), new Registered(registration));
            }
        }
        List<Registered> sorted = new ArrayList<>(byId.values());
        sorted.sort(Comparator.comparingInt(Registered::position).thenComparing(Registered::getId));
        return List.copyOf(sorted);
    }

    /**
     * The MIME types whose elements a tab of {@code mimeType} has, the nearest first: the type,
     * its base when it has a suffix, and the empty one that stands for every type.
     */
    static List<String> inherited(String mimeType) {
        List<String> types = new ArrayList<>();
        if (!mimeType.isEmpty()) {
            types.add(mimeType);
            int slash = mimeType.indexOf('/');
            int plus = mimeType.lastIndexOf('+');
            if (slash > 0 && plus > slash && plus < mimeType.length() - 1) {
                types.add(mimeType.substring(0, slash + 1) + mimeType.substring(plus + 1));
            }
        }
        types.add("");
        return types;
    }

    /**
     * Follows the layer, from the first call on: what was read is read again after a registration
     * changes.
     *
     * @return whether the layer is followed
     */
    private static boolean listening() {
        if (LISTENING.get()) {
            return true;
        }
        synchronized (LISTENING) {
            if (!LISTENING.get()) {
                try {
                    FileUtil.getConfigRoot().getFileSystem().addFileChangeListener(new Invalidator());
                    LISTENING.set(true);
                } catch (FileStateInvalidException ex) {
                    LOG.log(Level.FINE, "Cannot follow the layer", ex);
                }
            }
            return LISTENING.get();
        }
    }

    /** One registration: its metadata from the layer entry, its element made from its class. */
    private static final class Registered implements MultiViewDescription {

        private final LayerRegistration<MultiViewElement> registration;
        private final String displayName;
        private final String iconBase;
        private final int position;

        Registered(LayerRegistration<MultiViewElement> registration) {
            this.registration = registration;
            this.displayName = registration.attribute("displayName") instanceof String name
                    ? name : registration.id();
            this.iconBase = registration.attribute("iconBase") instanceof String icon ? icon : "";
            this.position = registration.attribute("position") instanceof Integer number
                    ? number : Integer.MAX_VALUE;
        }

        int position() {
            return position;
        }

        @Override
        public String getId() {
            return registration.id();
        }

        @Override
        public String getDisplayName() {
            return displayName;
        }

        @Override
        public String getIconBase() {
            return iconBase;
        }

        @Override
        public MultiViewElement createElement(Lookup context) {
            Objects.requireNonNull(context, "context");
            Class<? extends MultiViewElement> type = registration.type();
            try {
                Constructor<? extends MultiViewElement> withContext = null;
                try {
                    withContext = type.getConstructor(Lookup.class);
                } catch (NoSuchMethodException ex) {
                    // The constructor that takes nothing, then.
                }
                return withContext != null ? withContext.newInstance(context)
                        : type.getConstructor().newInstance();
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
                // Also what the constructor itself threw: the tab goes on with its other elements.
                LOG.log(Level.WARNING, "Cannot create the element " + getId()
                        + " (" + type.getName() + ")", ex);
                return null;
            }
        }

        @Override
        public String toString() {
            return "MultiViewDescription[" + getId() + "]";
        }
    }

    /** Forgets what was read when anything under {@code NbFx/MultiViews} changes. */
    private static final class Invalidator implements FileChangeListener {

        private static void changed(FileEvent event) {
            String path = event.getFile().getPath();
            if (path.equals(LayerPaths.MULTIVIEWS) || path.startsWith(LayerPaths.MULTIVIEWS + "/")
                    // The folder itself coming or going, with one of those above it.
                    || LayerPaths.MULTIVIEWS.startsWith(path + "/") || path.isEmpty()) {
                CACHE.clear();
            }
        }

        @Override
        public void fileFolderCreated(FileEvent event) {
            changed(event);
        }

        @Override
        public void fileDataCreated(FileEvent event) {
            changed(event);
        }

        @Override
        public void fileChanged(FileEvent event) {
            changed(event);
        }

        @Override
        public void fileDeleted(FileEvent event) {
            changed(event);
        }

        @Override
        public void fileRenamed(FileRenameEvent event) {
            // Under another name by now: whatever it was called, it may have been one of these.
            CACHE.clear();
        }

        @Override
        public void fileAttributeChanged(FileAttributeEvent event) {
            changed(event);
        }
    }
}
