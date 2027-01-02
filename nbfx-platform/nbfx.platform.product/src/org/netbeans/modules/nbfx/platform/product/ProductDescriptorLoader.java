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
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.netbeans.api.nbfx.product.AboutInfo;
import org.netbeans.api.nbfx.product.DesktopAssociation;
import org.netbeans.api.nbfx.product.Product;
import org.netbeans.api.nbfx.product.ProductIcons;
import org.netbeans.api.nbfx.product.ProductIdentity;
import org.netbeans.api.nbfx.product.ProductStyle;
import org.netbeans.api.nbfx.resources.ResourceRef;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;

/**
 * Loads the immutable {@code product.yaml} descriptor into validated {@link Product} values and
 * optional build-time family/variant selections.
 * <p>
 * The descriptor is the single product metadata source. Resource paths are relative to the
 * product's module ({@link ProductIdentity#id()}), which must be a NetBeans module code-name base
 * so {@code ResourceRef} resolution can use that module's class loader. Every required
 * policy/layout/shell id is validated by the {@link Product} constructor. Unknown keys, duplicate
 * keys, wrong types and malformed values fail with the descriptor source name and key path.
 */
public final class ProductDescriptorLoader {

    /** The descriptor schema version understood by this loader. */
    public static final int SCHEMA_VERSION = 1;

    private static final Pattern MODULE_CODE_NAME = Pattern.compile(
            "[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)+");

    private static final Set<String> PRODUCT_KEYS = Set.of(
            "id", "name", "version", "vendor", "license", "website", "copyright",
            "defaults", "icons", "style", "about", "associations");
    private static final Set<String> ROOT_KEYS = Set.of(
            "schema", "id", "name", "version", "vendor", "license", "website", "copyright",
            "defaults", "icons", "style", "about", "associations", "family", "variants");
    private static final Set<String> DEFAULT_KEYS = Set.of(
            "theme", "layout", "shell", "chromeProfile");
    private static final Set<String> ICON_KEYS = Set.of("window", "aboutLogo", "installer");
    private static final Set<String> STYLE_KEYS = Set.of(
            "stylesheets", "tokenResources", "rootStyleClasses");
    private static final Set<String> ABOUT_KEYS = Set.of(
            "description", "credits", "notices", "support");
    private static final Set<String> ASSOCIATION_KEYS = Set.of(
            "extension", "mimeType", "uriScheme", "actionId");
    private static final Set<String> FAMILY_KEYS = Set.of("id", "name");
    private static final Set<String> VARIANT_KEYS = Set.of(
            "id", "name", "clusters", "kits", "product");

    private ProductDescriptorLoader() {
    }

    /**
     * Loads a descriptor file and returns its base product metadata.
     *
     * @param path path to the descriptor
     * @return the validated base product
     * @throws IOException when the file cannot be read
     * @throws IllegalArgumentException when the descriptor is malformed
     */
    public static Product load(Path path) throws IOException {
        return loadDescriptor(path).product();
    }

    /**
     * Loads base product metadata from a reader.
     *
     * @param reader descriptor source
     * @param sourceName source name used in diagnostics
     * @return the validated base product
     * @throws IOException when the reader fails
     * @throws IllegalArgumentException when the descriptor is malformed
     */
    public static Product load(Reader reader, String sourceName) throws IOException {
        return loadDescriptor(reader, sourceName).product();
    }

    /**
     * Loads a descriptor file including optional family and variant metadata.
     *
     * @param path path to the descriptor
     * @return the validated descriptor
     * @throws IOException when the file cannot be read
     * @throws IllegalArgumentException when the descriptor is malformed
     */
    public static ProductDescriptor loadDescriptor(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return loadDescriptor(reader, path.toString());
        }
    }

    /**
     * Loads a descriptor from a reader including optional family and variant metadata.
     *
     * @param reader descriptor source
     * @param sourceName source name used in diagnostics
     * @return the validated descriptor
     * @throws IOException when the reader fails
     * @throws IllegalArgumentException when the descriptor is malformed
     */
    public static ProductDescriptor loadDescriptor(Reader reader, String sourceName)
            throws IOException {
        Objects.requireNonNull(reader, "reader");
        String source = sourceName == null || sourceName.isBlank()
                ? "<descriptor>" : sourceName;
        Object document = readDocument(reader, source);
        Map<String, Object> root = mapping(document, source, "$", ROOT_KEYS);
        Object schemaValue = required(root, "schema", source, "$.schema");
        if (!(schemaValue instanceof Integer schema)) {
            throw error(source, "$.schema", "must be the integer " + SCHEMA_VERSION);
        }
        if (schema != SCHEMA_VERSION) {
            throw error(source, "$.schema", "unsupported schema " + schema + " (expected "
                    + SCHEMA_VERSION + ")");
        }

        Product base = product(root, null, source, "$");
        ProductFamily family = null;
        List<ProductVariant> variants = List.of();
        boolean familyPresent = root.containsKey("family");
        boolean variantsPresent = root.containsKey("variants");
        if (variantsPresent && !familyPresent) {
            throw error(source, "$.family", "is required when variants are defined");
        }
        if (familyPresent && !variantsPresent) {
            throw error(source, "$.variants",
                    "at least one variant is required when family is defined");
        }
        if (familyPresent) {
            if (root.get("family") == null) {
                throw error(source, "$.family", "must be a mapping");
            }
            if (root.get("variants") == null) {
                throw error(source, "$.variants",
                        "at least one variant is required when family is defined");
            }
            Map<String, Object> familyMap = mapping(
                    root.get("family"), source, "$.family", FAMILY_KEYS);
            String familyId = requiredString(familyMap, "id", source, "$.family.id");
            String familyName = requiredString(familyMap, "name", source, "$.family.name");
            try {
                ProductVariant.requireId(familyId, "family.id");
                family = new ProductFamily(familyId, familyName);
            } catch (IllegalArgumentException ex) {
                throw error(source, "$.family.id", ex.getMessage(), ex);
            }
            Object variantsValue = root.get("variants");
            if (!(variantsValue instanceof List<?> list)) {
                throw error(source, "$.variants", "must be a list");
            }
            if (list.isEmpty()) {
                throw error(source, "$.variants",
                        "at least one variant is required when family is defined");
            }
            variants = variants(list, base, source);
        }
        try {
            return new ProductDescriptor(base, family, variants);
        } catch (IllegalArgumentException ex) {
            throw error(source, "$", ex.getMessage(), ex);
        }
    }

    private static List<ProductVariant> variants(List<?> values, Product base, String source) {
        List<ProductVariant> result = new ArrayList<>(values.size());
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < values.size(); i++) {
            String path = "$.variants[" + i + "]";
            Map<String, Object> map = mapping(values.get(i), source, path, VARIANT_KEYS);
            String id = requiredString(map, "id", source, path + ".id");
            try {
                ProductVariant.requireId(id, "variant.id");
            } catch (IllegalArgumentException ex) {
                throw error(source, path + ".id", ex.getMessage(), ex);
            }
            if (!ids.add(id)) {
                throw error(source, path + ".id", "duplicate variant id '" + id + "'");
            }
            String explicitName = optionalString(map, "name", source, path + ".name");
            List<String> clusters = requiredStringList(
                    map, "clusters", source, path + ".clusters");
            if (clusters.isEmpty()) {
                throw error(source, path + ".clusters",
                        "must select at least one NBM cluster");
            }
            Set<String> clusterIds = new HashSet<>();
            List<String> validClusters = new ArrayList<>(clusters.size());
            for (int j = 0; j < clusters.size(); j++) {
                String cluster = clusters.get(j);
                String clusterPath = path + ".clusters[" + j + "]";
                if (!clusterIds.add(cluster)) {
                    throw error(source, clusterPath, "duplicate cluster '" + cluster + "'");
                }
                try {
                    validClusters.add(ProductVariant.requireCluster(cluster));
                } catch (IllegalArgumentException ex) {
                    throw error(source, clusterPath, ex.getMessage(), ex);
                }
            }
            List<String> kits = stringList(map, "kits", source, path + ".kits");
            Set<String> kitIds = new HashSet<>();
            for (int j = 0; j < kits.size(); j++) {
                String kit = kits.get(j);
                String kitPath = path + ".kits[" + j + "]";
                if (!kitIds.add(kit)) {
                    throw error(source, kitPath, "duplicate kit '" + kit + "'");
                }
                try {
                    ProductVariant.requireKit(kit);
                } catch (IllegalArgumentException ex) {
                    throw error(source, kitPath, ex.getMessage(), ex);
                }
            }
            Product variantProduct = base;
            if (map.containsKey("product")) {
                Object productValue = map.get("product");
                if (productValue == null) {
                    throw error(source, path + ".product", "must be a mapping");
                }
                Map<String, Object> overrides = mapping(
                        productValue, source, path + ".product", PRODUCT_KEYS);
                variantProduct = product(overrides, base, source, path + ".product");
            }
            String name = explicitName == null ? variantProduct.identity().name() : explicitName;
            try {
                result.add(new ProductVariant(id, name, variantProduct, validClusters, kits));
            } catch (IllegalArgumentException ex) {
                throw error(source, path, ex.getMessage(), ex);
            }
        }
        return List.copyOf(result);
    }

    private static Object readDocument(Reader reader, String source) throws IOException {
        LoadSettings settings = LoadSettings.builder()
                .setLabel(source)
                .setAllowDuplicateKeys(false)
                .setAllowRecursiveKeys(false)
                .setMaxAliasesForCollections(0)
                .setParseComments(false)
                .build();
        Load load = new Load(settings);
        try {
            List<Object> documents = new ArrayList<>();
            for (Object document : load.loadAllFromReader(reader)) {
                documents.add(document);
            }
            if (documents.isEmpty() || documents.getFirst() == null) {
                throw error(source, "$", "descriptor is empty");
            }
            if (documents.size() > 1) {
                throw error(source, "$", "only one YAML document is allowed");
            }
            return documents.getFirst();
        } catch (YamlEngineException ex) {
            throw error(source, "$", "invalid YAML: " + ex.getMessage(), ex);
        }
    }

    private static Product product(Map<String, Object> map, Product base, String source,
            String path) {
        ProductIdentity identity = identity(map, base == null ? null : base.identity(),
                source, path);
        String module = identity.id();
        ProductIcons icons = icons(map, module, base == null ? null : base.icons(), source, path);
        ProductStyle style = style(map, module, base == null ? null : base.style(), source, path);

        String theme;
        String layout;
        String shell;
        String chromeProfile;
        if (!map.containsKey("defaults") && base != null) {
            theme = base.themePolicyId();
            layout = base.layoutId();
            shell = base.shellId();
            chromeProfile = base.chromeProfilePolicyId();
        } else {
            String defaultsPath = child(path, "defaults");
            Map<String, Object> defaults = mapping(
                    required(map, "defaults", source, defaultsPath),
                    source, defaultsPath, DEFAULT_KEYS);
            theme = requiredString(defaults, "theme", source, child(defaultsPath, "theme"));
            layout = requiredString(defaults, "layout", source, child(defaultsPath, "layout"));
            shell = requiredString(defaults, "shell", source, child(defaultsPath, "shell"));
            chromeProfile = requiredString(defaults, "chromeProfile", source,
                    child(defaultsPath, "chromeProfile"));
        }

        AboutInfo about = about(map, module, base == null ? null : base.about(), source, path);
        List<DesktopAssociation> associations = associations(
                map, base == null ? null : base.associations(), source, path);
        try {
            return new Product(identity, icons, style, theme, layout, shell, chromeProfile,
                    associations, about);
        } catch (IllegalArgumentException ex) {
            throw error(source, path, ex.getMessage(), ex);
        }
    }

    private static ProductIdentity identity(Map<String, Object> map, ProductIdentity base,
            String source, String path) {
        String id = identityField(map, "id", base == null ? null : base.id(), true,
                source, child(path, "id"));
        if (!MODULE_CODE_NAME.matcher(id).matches()) {
            throw error(source, child(path, "id"),
                    "must be a NetBeans module code-name base such as org.example.notes;"
                    + " it identifies the module that owns product resources");
        }
        String name = identityField(map, "name", base == null ? null : base.name(), true,
                source, child(path, "name"));
        String version = versionField(map, base == null ? null : base.version(),
                source, child(path, "version"));
        String vendor = identityField(map, "vendor", base == null ? null : base.vendor(), false,
                source, child(path, "vendor"));
        String license = identityField(map, "license", base == null ? null : base.license(), false,
                source, child(path, "license"));
        URI website = uriField(map, "website", base == null ? null : base.website(),
                source, child(path, "website"));
        String copyright = identityField(map, "copyright",
                base == null ? null : base.copyright(), false, source, child(path, "copyright"));
        try {
            return new ProductIdentity(id, name, version, vendor, license, website, copyright);
        } catch (IllegalArgumentException ex) {
            throw error(source, path, ex.getMessage(), ex);
        }
    }

    private static String identityField(Map<String, Object> map, String key, String inherited,
            boolean required, String source, String path) {
        if (!map.containsKey(key)) {
            if (required && inherited == null) {
                throw error(source, path, "is required");
            }
            return inherited;
        }
        Object value = map.get(key);
        if (required) {
            if (value == null) {
                throw error(source, path, "is required");
            }
            if (!(value instanceof String text)) {
                throw error(source, path, "must be a string");
            }
            if (text.isBlank()) {
                throw error(source, path, "must not be blank");
            }
            return text;
        }
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw error(source, path, "must be a string");
        }
        return text.isBlank() ? null : text;
    }

    private static ProductIcons icons(Map<String, Object> map, String module, ProductIcons base,
            String source, String path) {
        if (!map.containsKey("icons") && base != null) {
            return base;
        }
        String iconsPath = child(path, "icons");
        Map<String, Object> icons = optionalMapping(
                map, "icons", source, iconsPath, ICON_KEYS);
        List<ResourceRef> window = resourceList(
                icons, "window", module, source, child(iconsPath, "window"));
        ResourceRef aboutLogo = optionalResource(
                icons, "aboutLogo", module, source, child(iconsPath, "aboutLogo"));
        List<ResourceRef> installer = resourceList(
                icons, "installer", module, source, child(iconsPath, "installer"));
        return new ProductIcons(window, aboutLogo, installer);
    }

    private static ProductStyle style(Map<String, Object> map, String module, ProductStyle base,
            String source, String path) {
        if (!map.containsKey("style") && base != null) {
            return base;
        }
        String stylePath = child(path, "style");
        Map<String, Object> style = optionalMapping(
                map, "style", source, stylePath, STYLE_KEYS);
        List<ResourceRef> stylesheets = resourceList(
                style, "stylesheets", module, source, child(stylePath, "stylesheets"));
        List<ResourceRef> tokens = resourceList(
                style, "tokenResources", module, source, child(stylePath, "tokenResources"));
        List<String> rootClasses = stringList(
                style, "rootStyleClasses", source, child(stylePath, "rootStyleClasses"));
        for (int i = 0; i < rootClasses.size(); i++) {
            String value = rootClasses.get(i);
            if (value.isBlank() || value.chars().anyMatch(Character::isWhitespace)) {
                throw error(source, child(stylePath, "rootStyleClasses") + "[" + i + "]",
                        "must be a non-blank CSS style class token");
            }
        }
        return new ProductStyle(stylesheets, tokens, rootClasses);
    }

    private static AboutInfo about(Map<String, Object> map, String module, AboutInfo base,
            String source, String path) {
        if (!map.containsKey("about") && base != null) {
            return base;
        }
        String aboutPath = child(path, "about");
        Map<String, Object> about = optionalMapping(
                map, "about", source, aboutPath, ABOUT_KEYS);
        String description = optionalString(
                about, "description", source, child(aboutPath, "description"));
        List<String> credits = stringList(
                about, "credits", source, child(aboutPath, "credits"));
        List<ResourceRef> notices = resourceList(
                about, "notices", module, source, child(aboutPath, "notices"));
        URI support = optionalUri(about, "support", source, child(aboutPath, "support"));
        return new AboutInfo(description == null ? "" : description, credits, notices, support);
    }

    private static List<DesktopAssociation> associations(Map<String, Object> map,
            List<DesktopAssociation> base, String source, String path) {
        if (!map.containsKey("associations") && base != null) {
            return base;
        }
        String associationsPath = child(path, "associations");
        List<?> values = optionalList(map, "associations", source, associationsPath);
        List<DesktopAssociation> result = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            String entryPath = associationsPath + "[" + i + "]";
            Map<String, Object> entry = mapping(
                    values.get(i), source, entryPath, ASSOCIATION_KEYS);
            String extension = optionalString(
                    entry, "extension", source, child(entryPath, "extension"));
            String mimeType = optionalString(
                    entry, "mimeType", source, child(entryPath, "mimeType"));
            String uriScheme = optionalString(
                    entry, "uriScheme", source, child(entryPath, "uriScheme"));
            String actionId = requiredString(
                    entry, "actionId", source, child(entryPath, "actionId"));
            try {
                result.add(new DesktopAssociation(extension, mimeType, uriScheme, actionId));
            } catch (IllegalArgumentException ex) {
                throw error(source, entryPath, ex.getMessage(), ex);
            }
        }
        return List.copyOf(result);
    }

    private static Map<String, Object> optionalMapping(Map<String, Object> map, String key,
            String source, String path, Set<String> allowed) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return Map.of();
        }
        return mapping(map.get(key), source, path, allowed);
    }

    private static Map<String, Object> mapping(Object value, String source, String path,
            Set<String> allowed) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw error(source, path, "must be a mapping");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw error(source, path, "mapping keys must be strings");
            }
            if (!allowed.contains(key)) {
                throw error(source, path, "unknown key '" + key + "'");
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static List<?> optionalList(Map<String, Object> map, String key, String source,
            String path) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return List.of();
        }
        Object value = map.get(key);
        if (!(value instanceof List<?> list)) {
            throw error(source, path, "must be a list");
        }
        return list;
    }

    private static List<String> requiredStringList(Map<String, Object> map, String key,
            String source, String path) {
        Object value = required(map, key, source, path);
        if (!(value instanceof List<?> list)) {
            throw error(source, path, "must be a list");
        }
        return stringValues(list, source, path);
    }

    private static List<String> stringList(Map<String, Object> map, String key, String source,
            String path) {
        return stringValues(optionalList(map, key, source, path), source, path);
    }

    private static List<String> stringValues(List<?> values, String source, String path) {
        List<String> result = new ArrayList<>(values.size());
        for (int i = 0; i < values.size(); i++) {
            Object value = values.get(i);
            if (!(value instanceof String text)) {
                throw error(source, path + "[" + i + "]", "must be a string");
            }
            result.add(text);
        }
        return List.copyOf(result);
    }

    private static List<ResourceRef> resourceList(Map<String, Object> map, String key,
            String module, String source, String path) {
        List<?> values = optionalList(map, key, source, path);
        List<ResourceRef> result = new ArrayList<>(values.size());
        for (int i = 0; i < values.size(); i++) {
            result.add(resource(values.get(i), module, source, path + "[" + i + "]"));
        }
        return List.copyOf(result);
    }

    private static ResourceRef optionalResource(Map<String, Object> map, String key,
            String module, String source, String path) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return null;
        }
        return resource(map.get(key), module, source, path);
    }

    private static ResourceRef resource(Object value, String module, String source, String path) {
        if (!(value instanceof String text)) {
            throw error(source, path, "must be a module-relative path string");
        }
        try {
            return ResourceRef.of(module, text);
        } catch (IllegalArgumentException ex) {
            throw error(source, path, ex.getMessage(), ex);
        }
    }

    private static Object required(Map<String, Object> map, String key, String source,
            String path) {
        if (!map.containsKey(key) || map.get(key) == null) {
            throw error(source, path, "is required");
        }
        return map.get(key);
    }

    private static String requiredString(Map<String, Object> map, String key, String source,
            String path) {
        Object value = required(map, key, source, path);
        if (!(value instanceof String text)) {
            throw error(source, path, "must be a string");
        }
        if (text.isBlank()) {
            throw error(source, path, "must not be blank");
        }
        return text;
    }

    private static String versionField(Map<String, Object> map, String inherited, String source,
            String path) {
        if (!map.containsKey("version")) {
            if (inherited == null) {
                throw error(source, path, "is required");
            }
            return inherited;
        }
        Object value = map.get("version");
        if (value == null) {
            throw error(source, path, "is required");
        }
        if (!(value instanceof String text)) {
            String hint = value instanceof Number
                    ? "; quote numeric versions (e.g. version: \"1.2\")" : "";
            throw error(source, path, "must be a string" + hint);
        }
        if (text.isBlank()) {
            throw error(source, path, "must not be blank");
        }
        return text;
    }

    private static String optionalString(Map<String, Object> map, String key, String source,
            String path) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return null;
        }
        Object value = map.get(key);
        if (!(value instanceof String text)) {
            throw error(source, path, "must be a string");
        }
        return text.isBlank() ? null : text;
    }

    private static URI optionalUri(Map<String, Object> map, String key, String source,
            String path) {
        return uriField(map, key, null, source, path);
    }

    private static URI uriField(Map<String, Object> map, String key, URI inherited, String source,
            String path) {
        if (!map.containsKey(key)) {
            return inherited;
        }
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw error(source, path, "must be a string");
        }
        if (text.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(text);
            if (!uri.isAbsolute()) {
                throw error(source, path, "must be an absolute URI");
            }
            return uri;
        } catch (IllegalArgumentException ex) {
            if (ex instanceof DescriptorException) {
                throw ex;
            }
            throw error(source, path, "must be a valid absolute URI: " + ex.getMessage(), ex);
        }
    }

    private static String child(String path, String key) {
        return path + "." + key;
    }

    private static DescriptorException error(String source, String path, String message) {
        return new DescriptorException(source + ": " + path + ": " + message);
    }

    private static DescriptorException error(String source, String path, String message,
            Throwable cause) {
        return new DescriptorException(source + ": " + path + ": " + message, cause);
    }

    /** A descriptor validation failure; an {@link IllegalArgumentException}. */
    public static final class DescriptorException extends IllegalArgumentException {

        private static final long serialVersionUID = 1L;

        DescriptorException(String message) {
            super(message);
        }

        DescriptorException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
