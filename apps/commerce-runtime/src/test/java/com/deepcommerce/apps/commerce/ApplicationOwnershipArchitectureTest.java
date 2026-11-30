package com.deepcommerce.apps.commerce;

import com.deepcommerce.common.persistence.flyway.ApplicationMigrationManifest;
import org.junit.jupiter.api.Test;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicationOwnershipArchitectureTest {
    private final ApplicationMigrationManifest ownership = new ApplicationMigrationManifest();
    private final Path root = Path.of(System.getProperty("basedir", "."), "..", "..").normalize();

    @Test
    void runtimeArtifactsIncludeTheirAssignedModulesWithoutCrossApplicationDependencies() throws Exception {
        var graph = readReactorGraph();
        for (var application : ownership.applications().values()) {
            String runtime = application.id() + "-runtime";
            var reachable = new HashSet<String>();
            visitDependencies(runtime, application.id(), graph, reachable);
            assertThat(reachable).as("modules assembled into %s", runtime)
                    .containsAll(application.domainModules())
                    .containsAll(application.adapterModules())
                    .containsAll(application.channelModules());
        }
    }

    @Test
    void aTransitiveDependencyOnAnotherApplicationsModuleFailsTheBoundary() throws Exception {
        var graph = readReactorGraph();
        var patched = new HashSet<>(graph.get("payment-service"));
        patched.add("admin-bff-service");
        graph.put("payment-service", patched);

        assertThatThrownBy(() -> visitDependencies("payment-runtime", "payment", graph, new HashSet<>()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("payment-service -> admin-bff-service")
                .hasMessageContaining("management");
    }

    private void visitDependencies(String source, String app, Map<String, Set<String>> graph, Set<String> visited) {
        var dependencies = graph.get(source);
        if (dependencies == null) {
            throw new IllegalStateException("Missing reactor module: " + source);
        }
        for (String dependency : dependencies) {
            var owner = ownership.ownerForModule(dependency);
            if (owner.isPresent() && !owner.get().equals(app)) {
                throw new IllegalStateException(source + " -> " + dependency + " crosses "
                        + app + " -> " + owner.get() + " ownership");
            }
            if (visited.add(dependency)) {
                visitDependencies(dependency, app, graph, visited);
            }
        }
    }

    private Map<String, Set<String>> readReactorGraph() throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var parser = factory.newDocumentBuilder();
        var xpath = XPathFactory.newInstance().newXPath();
        var parent = parser.parse(root.resolve("pom.xml").toFile());
        var modules = (NodeList) xpath.evaluate("/project/modules/module", parent, XPathConstants.NODESET);
        var graph = new HashMap<String, Set<String>>();
        var internalDependencies = xpath.compile(
                "/project/dependencies/dependency[groupId='com.deepcommerce' and not(scope='test')]/artifactId"
                + " | /project/profiles/profile/dependencies/dependency"
                + "[groupId='com.deepcommerce' and not(scope='test')]/artifactId");
        var inherited = readDependencies((NodeList) internalDependencies.evaluate(parent, XPathConstants.NODESET));
        for (int i = 0; i < modules.getLength(); i++) {
            var pom = parser.parse(root.resolve(modules.item(i).getTextContent().trim()).resolve("pom.xml").toFile());
            String artifact = xpath.evaluate("/project/artifactId", pom);
            var dependencies = readDependencies((NodeList) internalDependencies.evaluate(pom, XPathConstants.NODESET));
            dependencies.addAll(inherited);
            if (graph.put(artifact, dependencies) != null) {
                throw new IllegalStateException("Duplicate reactor artifact: " + artifact);
            }
        }
        return graph;
    }

    private Set<String> readDependencies(NodeList artifactIds) {
        var dependencies = new HashSet<String>();
        for (int i = 0; i < artifactIds.getLength(); i++) {
            dependencies.add(artifactIds.item(i).getTextContent().trim());
        }
        return dependencies;
    }
}
