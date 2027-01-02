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
package org.netbeans.modules.nbfx.platform.product;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.lang.model.SourceVersion;
import org.netbeans.api.nbfx.product.AboutInfo;
import org.netbeans.api.nbfx.product.DesktopAssociation;
import org.netbeans.api.nbfx.product.Product;
import org.netbeans.api.nbfx.product.ProductIcons;
import org.netbeans.api.nbfx.product.ProductStyle;
import org.netbeans.api.nbfx.resources.ResourceRef;

/**
 * Generates the public no-argument {@link org.netbeans.api.nbfx.product.ProductProvider}
 * implementation for a validated {@link Product}. The generated source depends only on
 * {@code api.product}, {@code api.resources} and {@code org.openide.util.lookup}; product modules
 * never import this implementation module.
 */
public final class ProductProviderGenerator {

    private ProductProviderGenerator() {
    }

    /**
     * Generates provider source for {@code product}.
     *
     * @param product validated product metadata
     * @param packageName target Java package
     * @param className provider class name
     * @return Java source text
     */
    public static String generate(Product product, String packageName, String className) {
        Objects.requireNonNull(product, "product");
        Objects.requireNonNull(packageName, "packageName");
        Objects.requireNonNull(className, "className");
        if (!SourceVersion.isName(packageName)) {
            throw new IllegalArgumentException("packageName is not a valid Java package: "
                    + packageName);
        }
        if (!SourceVersion.isIdentifier(className) || SourceVersion.isKeyword(className)) {
            throw new IllegalArgumentException("className is not a valid Java class name: "
                    + className);
        }
        String productModule = product.identity().id();
        if (!packageName.equals(productModule) && !packageName.startsWith(productModule + ".")) {
            throw new IllegalArgumentException("packageName must be in product module "
                    + productModule + " or one of its subpackages: " + packageName);
        }

        StringBuilder out = new StringBuilder(2048);
        out.append("package ").append(packageName).append(";\n\n")
                .append("import java.net.URI;\n")
                .append("import java.util.List;\n")
                .append("import org.netbeans.api.nbfx.product.AboutInfo;\n")
                .append("import org.netbeans.api.nbfx.product.DesktopAssociation;\n")
                .append("import org.netbeans.api.nbfx.product.Product;\n")
                .append("import org.netbeans.api.nbfx.product.ProductIdentity;\n")
                .append("import org.netbeans.api.nbfx.product.ProductIcons;\n")
                .append("import org.netbeans.api.nbfx.product.ProductProvider;\n")
                .append("import org.netbeans.api.nbfx.product.ProductStyle;\n")
                .append("import org.netbeans.api.nbfx.resources.ResourceRef;\n")
                .append("import org.openide.util.lookup.ServiceProvider;\n\n")
                .append("/** Generated from the product descriptor; do not edit. */\n")
                .append("@ServiceProvider(service = ProductProvider.class)\n")
                .append("public final class ").append(className)
                .append(" implements ProductProvider {\n\n")
                .append("    private static final Product PRODUCT = new Product(\n")
                .append("            new ProductIdentity(")
                .append(string(product.identity().id())).append(", ")
                .append(string(product.identity().name())).append(", ")
                .append(string(product.identity().version())).append(",\n")
                .append("                    ").append(string(product.identity().vendor()))
                .append(", ").append(string(product.identity().license())).append(",\n")
                .append("                    ").append(uri(product.identity().website()))
                .append(", ").append(string(product.identity().copyright())).append("),\n")
                .append("            new ProductIcons(")
                .append(resourceList(product.icons().windowIcons())).append(",\n")
                .append("                    ").append(resource(product.icons().aboutLogo()))
                .append(",\n")
                .append("                    ").append(resourceList(product.icons().installerIcons()))
                .append("),\n")
                .append("            new ProductStyle(")
                .append(resourceList(product.style().stylesheets())).append(",\n")
                .append("                    ")
                .append(resourceList(product.style().tokenResources())).append(",\n")
                .append("                    ")
                .append(stringList(product.style().rootStyleClasses())).append("),\n")
                .append("            ").append(string(product.themePolicyId())).append(",\n")
                .append("            ").append(string(product.layoutId())).append(",\n")
                .append("            ").append(string(product.shellId())).append(",\n")
                .append("            ").append(string(product.chromeProfilePolicyId())).append(",\n")
                .append("            ").append(associations(product.associations())).append(",\n")
                .append("            new AboutInfo(")
                .append(string(product.about().description())).append(",\n")
                .append("                    ")
                .append(stringList(product.about().credits())).append(",\n")
                .append("                    ")
                .append(resourceList(product.about().notices())).append(",\n")
                .append("                    ").append(uri(product.about().support()))
                .append("));\n\n")
                .append("    public ").append(className).append("() {\n    }\n\n")
                .append("    @Override\n")
                .append("    public Product product() {\n")
                .append("        return PRODUCT;\n")
                .append("    }\n")
                .append("}\n");
        return out.toString();
    }

    /**
     * Writes generated provider source, creating parent directories as needed.
     *
     * @param product validated product metadata
     * @param packageName target Java package
     * @param className provider class name
     * @param target output source file
     * @throws IOException when the file cannot be written
     */
    public static void write(Product product, String packageName, String className, Path target)
            throws IOException {
        Objects.requireNonNull(target, "target");
        String source = generate(product, packageName, className);
        Path parent = target.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(target, source, StandardCharsets.UTF_8);
    }

    private static String associations(List<DesktopAssociation> associations) {
        if (associations.isEmpty()) {
            return "List.of()";
        }
        return "List.of(\n" + associations.stream()
                .map(association -> "                    new DesktopAssociation("
                        + string(association.extension()) + ", "
                        + string(association.mimeType()) + ",\n"
                        + "                            " + string(association.uriScheme()) + ", "
                        + string(association.actionId()) + ")")
                .collect(Collectors.joining(",\n"))
                + ")";
    }

    private static String resourceList(List<ResourceRef> refs) {
        if (refs.isEmpty()) {
            return "List.of()";
        }
        if (refs.size() == 1) {
            return "List.of(" + resource(refs.getFirst()) + ")";
        }
        return "List.of(" + refs.stream().map(ProductProviderGenerator::resource)
                .collect(Collectors.joining(", ")) + ")";
    }

    private static String resource(ResourceRef ref) {
        return ref == null ? "null"
                : "ResourceRef.of(" + string(ref.module()) + ", " + string(ref.path()) + ")";
    }

    private static String stringList(List<String> values) {
        return "List.of(" + values.stream().map(ProductProviderGenerator::string)
                .collect(Collectors.joining(", ")) + ")";
    }

    private static String uri(URI value) {
        return value == null ? "null" : "URI.create(" + string(value.toString()) + ")";
    }

    private static String string(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20 || c == 0x7f) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
