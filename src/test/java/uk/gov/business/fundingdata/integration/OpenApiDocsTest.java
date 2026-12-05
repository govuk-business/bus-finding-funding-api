package uk.gov.business.fundingdata.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class OpenApiDocsTest extends IntegrationTestBase {

    // A part of a path in braces, such as {id}.
    private static final Pattern PATH_PARAMETER = Pattern.compile("\\{([^}]+)}");

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void specificationIsPublishedWithoutTokenInOpenApi31() {
        assertThat(specification().get("openapi").asString()).startsWith("3.1");
    }

    // The HMPPS services check their specification with the swagger-parser library. It cannot be used here
    // yet: it needs an older version of the library that springdoc builds the specification with, and the
    // two cannot be loaded together. These checks cover the mistakes that are most likely.
    @Test
    void specificationIsWellFormed() {
        var spec = specification();

        assertThat(spec.at("/info/title").asString()).isNotBlank();
        assertThat(spec.at("/info/version").asString()).isNotBlank();

        // Every reference points to something in the document.
        assertThat(references(spec).toList()).isNotEmpty().allSatisfy(reference -> {
            assertThat(reference).startsWith("#/");
            assertThat(spec.at(reference.substring(1)).isMissingNode())
                    .describedAs(reference)
                    .isFalse();
        });

        var operationIds = new ArrayList<String>();
        for (var path : spec.get("paths").properties()) {
            for (var method : path.getValue().properties()) {
                var operation = method.getValue();
                var name = method.getKey() + " " + path.getKey();

                operationIds.add(operation.get("operationId").asString());
                assertThat(operation.get("responses").propertyNames())
                        .describedAs(name + " responses")
                        .isNotEmpty();

                // Every part of the path in braces is described as a required parameter.
                var declared = operation
                        .path("parameters")
                        .valueStream()
                        .filter(parameter -> parameter.get("in").asString().equals("path")
                                && parameter.get("required").asBoolean())
                        .map(parameter -> parameter.get("name").asString())
                        .toList();
                var inPath = PATH_PARAMETER
                        .matcher(path.getKey())
                        .results()
                        .map(match -> match.group(1))
                        .toList();
                assertThat(declared).describedAs(name + " path parameters").containsExactlyInAnyOrderElementsOf(inPath);
            }
        }
        assertThat(operationIds).doesNotHaveDuplicates();
    }

    @Test
    void documentationPageIsPublishedWithoutToken() {
        webTestClient
                .get()
                .uri("/docs")
                .exchange()
                .expectStatus()
                .is3xxRedirection()
                .expectHeader()
                .value("Location", location -> assertThat(location).contains("/swagger-ui/index.html"));

        webTestClient
                .get()
                .uri("/swagger-ui/index.html")
                .exchange()
                .expectStatus()
                .isOk();
    }

    @Test
    void specificationSaysTheSchemesNeedToken() {
        var spec = specification();
        var scheme = spec.at("/components/securitySchemes/token");

        assertThat(scheme.get("type").asString()).isEqualTo("http");
        assertThat(scheme.get("scheme").asString()).isEqualTo("bearer");
        for (var path : List.of("/v1/schemes", "/v1/schemes/{id}")) {
            var operation = spec.get("paths").get(path).get("get");

            assertThat(operation.get("security").toString()).isEqualTo("""
                    [{"token":[]}]""");
            assertThat(operation.get("responses").propertyNames()).contains("401", "403");
        }
    }

    @Test
    void specificationHasTheSamePathsFiltersAndResponsesAsTheTypeScriptApi() {
        var paths = specification().get("paths");
        var typeScriptPaths = typeScriptSpecification().get("paths");

        assertThat(paths.propertyNames()).containsExactlyInAnyOrderElementsOf(typeScriptPaths.propertyNames());

        for (var path : typeScriptPaths.propertyNames()) {
            var operation = paths.get(path).get("get");
            var typeScriptOperation = typeScriptPaths.get(path).get("get");

            assertThat(operation.get("operationId").asString())
                    .isEqualTo(typeScriptOperation.get("operationId").asString());
            assertThat(Parameter.of(operation)).containsExactlyInAnyOrderElementsOf(Parameter.of(typeScriptOperation));
            // Every response the TypeScript API documents is still documented. 403 is new: a token can lack
            // the role.
            assertThat(operation.get("responses").propertyNames())
                    .containsAll(typeScriptOperation.get("responses").propertyNames());
        }
    }

    @Test
    void publishedSchemeFormatHasTheSamePropertiesAsTheTypeScriptApi() {
        var schemas = specification().at("/components/schemas");
        var typeScriptSchemas = typeScriptSpecification().at("/components/schemas");

        for (var name : List.of("Scheme", "SchemeList", "Problem")) {
            var schema = schemas.get(name);
            var typeScriptSchema = typeScriptSchemas.get(name);

            assertThat(schema.get("properties").propertyNames())
                    .describedAs(name + " properties")
                    .containsExactlyInAnyOrderElementsOf(
                            typeScriptSchema.get("properties").propertyNames());
            assertThat(strings(schema.get("required")))
                    .describedAs(name + " required properties")
                    .containsExactlyInAnyOrderElementsOf(strings(typeScriptSchema.get("required")));
        }

        assertThat(schemas.at("/Scheme/properties/areas").toString() + schemas.get("Areas"))
                .contains("countries", "regions", "localAuthorities");
        assertThat(schemas.get("Amount").get("properties").propertyNames()).containsExactlyInAnyOrder("min", "max");
    }

    private JsonNode specification() {
        var body = webTestClient
                .get()
                .uri("/openapi.json")
                .accept(MediaType.APPLICATION_JSON)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        return jsonMapper.readTree(body);
    }

    // The specification of the TypeScript API this replaces.
    private JsonNode typeScriptSpecification() {
        return jsonMapper.readTree(resource("/expected/current-openapi.json"));
    }

    // Every "$ref" in the document, at any depth.
    private static Stream<String> references(JsonNode node) {
        return switch (node) {
            case ObjectNode object ->
                object.properties().stream()
                        .flatMap(property -> property.getKey().equals("$ref")
                                ? Stream.of(property.getValue().asString())
                                : references(property.getValue()));
            case ArrayNode array -> array.valueStream().flatMap(OpenApiDocsTest::references);
            default -> Stream.empty();
        };
    }

    private static List<String> strings(JsonNode array) {
        return array.valueStream().map(JsonNode::asString).toList();
    }

    // A parameter of an endpoint: its name, and where it goes, which is "query" or "path".
    private record Parameter(String name, String in) {

        static List<Parameter> of(JsonNode operation) {
            return operation
                    .path("parameters")
                    .valueStream()
                    .map(parameter -> new Parameter(
                            parameter.get("name").asString(),
                            parameter.get("in").asString()))
                    .toList();
        }
    }
}
