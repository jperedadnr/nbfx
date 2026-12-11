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
package org.netbeans.modules.nbfx.api.editor.processors;

import java.util.List;
import java.util.Set;
import javax.annotation.processing.Processor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import org.netbeans.api.nbfx.layer.LayerPaths;
import org.netbeans.spi.nbfx.multiview.MultiViewElement;
import org.netbeans.spi.nbfx.multiview.MultiViewElementRegistration;
import org.openide.filesystems.annotations.LayerBuilder;
import org.openide.filesystems.annotations.LayerGeneratingProcessor;
import org.openide.filesystems.annotations.LayerGenerationException;
import org.openide.util.Lookup;
import org.openide.util.lookup.ServiceProvider;

/**
 * Generates the layer entries for {@link MultiViewElementRegistration}:
 * {@code NbFx/MultiViews/<mimeType>/<id>.instance} for each MIME type, and
 * {@code NbFx/MultiViews/<id>.instance} for the empty one, with the display name, icon and
 * position of the element.
 *
 * @since 1.7
 */
@ServiceProvider(service = Processor.class)
public class MultiViewElementRegistrationProcessor extends LayerGeneratingProcessor {

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of(MultiViewElementRegistration.class.getCanonicalName());
    }

    @Override
    protected boolean handleProcess(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv)
            throws LayerGenerationException {
        if (roundEnv.processingOver()) {
            return false;
        }
        for (Element element : roundEnv.getElementsAnnotatedWith(MultiViewElementRegistration.class)) {
            MultiViewElementRegistration registration = element.getAnnotation(MultiViewElementRegistration.class);
            if (registration == null) {
                continue;
            }
            TypeElement type = elementClass(element, registration);
            String binaryName = processingEnv.getElementUtils().getBinaryName(type).toString();
            String id = registration.id().isEmpty() ? binaryName : registration.id();
            // The binary name of a nested class has a '$', which a given id has no use for.
            if (!id.matches(registration.id().isEmpty() ? "[\\w.$-]+" : "[\\w.-]+")) {
                throw new LayerGenerationException("The id may have letters, digits, '_', '.' and '-' only: " + id,
                        element, processingEnv, registration, "id");
            }
            if (registration.mimeType().length == 0) {
                throw new LayerGenerationException("You must specify mimeType",
                        element, processingEnv, registration, "mimeType");
            }
            LayerBuilder builder = layer(element);
            for (String mimeType : registration.mimeType()) {
                if (!mimeType.isEmpty() && !mimeType.matches("[A-Za-z0-9][\\w.+-]*/[A-Za-z0-9][\\w.+-]*")) {
                    throw new LayerGenerationException("Not a MIME type: " + mimeType,
                            element, processingEnv, registration, "mimeType");
                }
                String folder = mimeType.isEmpty() ? LayerPaths.MULTIVIEWS : LayerPaths.MULTIVIEWS + "/" + mimeType;
                // A class entry, read without being created: the element is made by its tab, with
                // the context of that tab, when it is first shown.
                LayerBuilder.File file = builder.file(folder + "/" + id + ".instance");
                file.stringvalue("instanceClass", binaryName);
                file.bundlevalue("displayName", registration.displayName(), registration, "displayName");
                if (!registration.iconBase().isEmpty()) {
                    builder.validateResource(registration.iconBase(), element, registration, "iconBase", true);
                    file.stringvalue("iconBase", registration.iconBase());
                }
                file.intvalue("position", registration.position());
                file.write();
            }
        }
        return true;
    }

    /**
     * The annotated class, checked: public, a {@link MultiViewElement}, one that can be created -
     * not abstract, not an inner class - with a public constructor that takes a {@link Lookup}
     * or nothing.
     */
    private TypeElement elementClass(Element element, MultiViewElementRegistration registration)
            throws LayerGenerationException {
        if (element.getKind() != ElementKind.CLASS) {
            throw new LayerGenerationException("Only a class can be registered as a MultiViewElement",
                    element, processingEnv, registration);
        }
        TypeElement type = (TypeElement) element;
        TypeMirror elementType = processingEnv.getElementUtils()
                .getTypeElement(MultiViewElement.class.getCanonicalName()).asType();
        if (!processingEnv.getTypeUtils().isAssignable(type.asType(), elementType)) {
            throw new LayerGenerationException("Not assignable to " + MultiViewElement.class.getName(),
                    element, processingEnv, registration);
        }
        for (Element outer = type; outer instanceof TypeElement enclosing; outer = outer.getEnclosingElement()) {
            if (!enclosing.getModifiers().contains(Modifier.PUBLIC)) {
                throw new LayerGenerationException("Class must be public", element, processingEnv, registration);
            }
        }
        if (type.getNestingKind().isNested() && !type.getModifiers().contains(Modifier.STATIC)) {
            throw new LayerGenerationException("A nested class must be static", element, processingEnv, registration);
        }
        if (type.getModifiers().contains(Modifier.ABSTRACT)) {
            throw new LayerGenerationException("Class must not be abstract", element, processingEnv, registration);
        }
        TypeElement lookupElement = processingEnv.getElementUtils().getTypeElement(Lookup.class.getCanonicalName());
        for (ExecutableElement constructor : ElementFilter.constructorsIn(type.getEnclosedElements())) {
            if (!constructor.getModifiers().contains(Modifier.PUBLIC)) {
                continue;
            }
            List<? extends VariableElement> parameters = constructor.getParameters();
            if (parameters.isEmpty() || parameters.size() == 1 && lookupElement != null
                    && processingEnv.getTypeUtils().isSameType(parameters.get(0).asType(), lookupElement.asType())) {
                return type;
            }
        }
        throw new LayerGenerationException("Class must have a public constructor that takes a "
                + Lookup.class.getName() + " or nothing", element, processingEnv, registration);
    }
}
