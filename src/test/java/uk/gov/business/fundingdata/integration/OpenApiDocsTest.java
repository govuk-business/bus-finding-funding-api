package uk.gov.business.fundingdata.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.business.fundingdata.config.OpenApiConfiguration;
import uk.gov.business.fundingdata.constants.OriginKind;

class OpenApiDocsTest extends IntegrationTestBase {

    // A part of a path in braces, such as {id}.
    private static final Pattern PATH_PARAMETER = Pattern.compile("\\{([^}]+)}");

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void specificationMarksEachDetailThatIsOnlyForOneType() {
        var spec = specification();
        var marks = new TreeMap<String, String>();
        for (Map.Entry<String, JsonNode> property :
                spec.at("/components/schemas/Scheme/properties").properties()) {
            JsonNode type = property.getValue().get(OpenApiConfiguration.FOR_TYPE);
            if (type != null) {
                marks.put(property.getKey(), type.asString());
            }
        }

        assertThat(marks)
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "interestRate", "loan",
                        "repaymentTerm", "loan",
                        "fees", "loan",
                        "contribution", "grant",
                        "paidInArrears", "grant",
                        "subsidyControlApplies", "grant",
                        "investmentType", "equity",
                        "ownershipExchangeRequired", "equity",
                        "followOnInvestmentAvailable", "equity"));
        // And nowhere else in the specification.
        assertThat(spec.findValues(OpenApiConfiguration.FOR_TYPE)).hasSize(marks.size());
    }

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
        for (Map.Entry<String, JsonNode> path : spec.get("paths").properties()) {
            for (Map.Entry<String, JsonNode> method : path.getValue().properties()) {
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
    void specificationSaysTheSchemesAndTheListsNeedToken() {
        var spec = specification();
        var scheme = spec.at("/components/securitySchemes/token");

        assertThat(scheme.get("type").asString()).isEqualTo("http");
        assertThat(scheme.get("scheme").asString()).isEqualTo("bearer");
        for (var path : List.of(
                "/v1/schemes", "/v1/schemes/{id}", "/v1/schemes/{id}/history", "/v1/scheme-origins", "/v1/lists")) {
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

        // The lists, the history and the origins are published by this API only: they were added after it replaced the
        // TypeScript API. A path that is on one side and not named here fails, so a difference is always a decision.
        var expectedPaths = new ArrayList<>(typeScriptPaths.propertyNames());
        expectedPaths.add("/v1/lists");
        expectedPaths.add("/v1/schemes/{id}/history");
        expectedPaths.add("/v1/scheme-origins");
        expectedPaths.add("/v1/scheme-changes");
        expectedPaths.add("/v1/schemes/{id}/page-unchanged");
        assertThat(paths.propertyNames()).containsExactlyInAnyOrderElementsOf(expectedPaths);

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

            var expected = new ArrayList<>(typeScriptSchema.get("properties").propertyNames());
            // Published by this API only. As with the paths, a difference is always a decision.
            if (name.equals("Scheme")) {
                expected.add("pageUnchangedOn");
            }
            assertThat(schema.get("properties").propertyNames())
                    .describedAs(name + " properties")
                    .containsExactlyInAnyOrderElementsOf(expected);
            assertThat(strings(schema.get("required")))
                    .describedAs(name + " required properties")
                    .containsExactlyInAnyOrderElementsOf(strings(typeScriptSchema.get("required")));
        }

        assertThat(schemas.get("Areas").get("properties").propertyNames())
                .containsExactlyInAnyOrder("countries", "regions", "localAuthorities");
        assertThat(schemas.get("Amount").get("properties").propertyNames()).containsExactlyInAnyOrder("min", "max");
    }

    @Test
    void specificationDescribesRecordingThatPageHasNotChanged() {
        var spec = specification();
        var operation = spec.get("paths").get("/v1/schemes/{id}/page-unchanged").get("put");
        assertThat(operation.get("responses").propertyNames())
                .containsExactlyInAnyOrder("204", "400", "401", "403", "404", "415");
        assertThat(operation.get("security").toString()).isEqualTo("""
                [{"token":[]}]""");

        var schemas = spec.at("/components/schemas");
        assertThat(strings(schemas.at("/PageUnchanged/required"))).containsExactlyInAnyOrder("url", "unchangedOn");
        assertThat(schemas.at("/PageUnchanged/additionalProperties")).hasToString("false");
        // The validator relies on this to leave it out of what it looks for on a page
        assertThat(schemas.at("/Scheme/properties/pageUnchangedOn/readOnly").asBoolean())
                .isTrue();
    }

    @Test
    void specificationDescribesTheListsAndWhichOfTheirPropertiesCanBeMissing() {
        var schemas = specification().at("/components/schemas");

        // Every list is always there, even if it is empty.
        assertThat(strings(schemas.at("/Lists/required")))
                .isNotEmpty()
                .containsExactlyInAnyOrderElementsOf(
                        schemas.at("/Lists/properties").propertyNames());
        assertThat(strings(schemas.at("/ListValue/required"))).containsExactlyInAnyOrder("code", "name");
        // Only a county has districts.
        assertThat(strings(schemas.at("/AreaValue/required"))).containsExactlyInAnyOrder("code", "name", "level");
        assertThat(strings(schemas.at("/AreaValue/properties/districts/type")))
                .containsExactlyInAnyOrder("array", "null");
        assertThat(strings(schemas.at("/AreaGroup/required")))
                .containsExactlyInAnyOrder("code", "name", "kind", "localAuthorities");
    }

    @Test
    void specificationDescribesTheHistoryAndWhichOfItsPropertiesCanBeMissing() {
        var schemas = specification().at("/components/schemas");

        assertThat(strings(schemas.at("/SchemeHistory/required"))).containsExactlyInAnyOrder("id", "count", "versions");
        assertThat(strings(schemas.at("/SchemeVersion/required")))
                .containsExactlyInAnyOrder("version", "change", "changedAt", "scheme");
        for (var name : List.of("service", "tokenId", "person", "changeSetId", "sourceType", "checkedBy")) {
            assertThat(strings(schemas.at("/SchemeVersion/properties/" + name + "/type")))
                    .describedAs(name)
                    .containsExactlyInAnyOrder("string", "null");
        }
        // Not described as a Scheme, because an old version has the format of its time
        var scheme = schemas.at("/SchemeVersion/properties/scheme");
        assertThat(scheme.path("type").asString()).as(scheme.toString()).isEqualTo("object");
        assertThat(schemas.has("JsonNode")).isFalse();
        assertThat(scheme.path("additionalProperties").asBoolean()).isTrue();
        assertThat(scheme.has("$ref")).isFalse();
    }

    @Test
    void specificationSaysWhichOriginsHaveReference() {
        var schemas = specification().at("/components/schemas");

        assertThat(references(schemas.at("/Origin/oneOf")).toList())
                .containsExactly(
                        "#/components/schemas/WorkbookOrigin",
                        "#/components/schemas/ValidatorOrigin",
                        "#/components/schemas/HandOrigin");
        assertThat(schemas.at("/Origin/discriminator/propertyName").asString()).isEqualTo("kind");
        assertThat(schemas.at("/Origin/discriminator/mapping").propertyNames())
                .containsExactlyInAnyOrderElementsOf(OriginKind.codes());
        assertThat(schemas.get("Origin").has("properties")).isFalse();

        for (var name : List.of("WorkbookOrigin", "ValidatorOrigin")) {
            assertThat(strings(schemas.at("/" + name + "/required")))
                    .describedAs(name)
                    .containsExactlyInAnyOrder("kind", "reference");
            assertThat(schemas.at("/" + name + "/properties/reference/maxLength")
                            .asInt())
                    .isEqualTo(500);
        }
        assertThat(strings(schemas.at("/HandOrigin/required"))).containsExactly("kind");
        // It has no reference, and null means the same as leaving it out
        assertThat(schemas.at("/HandOrigin/properties").propertyNames()).containsExactlyInAnyOrder("kind", "reference");
        assertThat(schemas.at("/HandOrigin/properties/reference/type").asString())
                .isEqualTo("null");

        // It must be sent, and is not published
        assertThat(strings(schemas.at("/NewScheme/required"))).containsExactly("origin");
        assertThat(schemas.at("/Scheme/properties").has("origin")).isFalse();
        assertThat(strings(schemas.at("/SchemeOrigin/required")))
                .containsExactlyInAnyOrder("id", "name", "status", "version", "origin");
        for (var name : List.of("sourceType", "checkedBy")) {
            assertThat(strings(schemas.at("/SchemeOrigin/properties/" + name + "/type")))
                    .describedAs(name)
                    .containsExactlyInAnyOrder("string", "null");
        }
        assertThat(strings(schemas.at("/SchemeOrigins/required"))).containsExactlyInAnyOrder("count", "schemes");
    }

    @Test
    void specificationDescribesWhatHappenedToSetOfChanges() {
        var spec = specification();
        var operation = spec.at("/paths/~1v1~1scheme-changes/post");
        var schemas = spec.at("/components/schemas");

        assertThat(operation.get("security").toString()).isEqualTo("""
                [{"token":[]}]""");
        assertThat(operation.get("responses").propertyNames())
                .containsExactlyInAnyOrder("200", "400", "401", "403", "412", "415");
        assertThat(strings(schemas.at("/ChangeSetResult/required")))
                .containsExactlyInAnyOrder("mode", "saved", "counts", "results", "notInSet");
        assertThat(strings(schemas.at("/ChangeSetCounts/required")))
                .containsExactlyInAnyOrder("added", "changed", "closed", "unchanged");
        assertThat(strings(schemas.at("/ChangeSetOutcome/required"))).containsExactlyInAnyOrder("id", "outcome");
        for (var name : List.of("version", "newVersion")) {
            assertThat(strings(schemas.at("/ChangeSetOutcome/properties/" + name + "/type")))
                    .describedAs(name)
                    .containsExactlyInAnyOrder("integer", "null");
        }
        assertThat(strings(schemas.at("/ChangeSetOutcome/properties/changedProperties/type")))
                .containsExactlyInAnyOrder("array", "null");
        assertThat(strings(schemas.at("/ProblemError/properties/schemeId/type")))
                .containsExactlyInAnyOrder("string", "null");
        assertThat(strings(schemas.at("/ProblemError/required"))).doesNotContain("schemeId");
    }

    // Only what is sent is closed. What is read stays open, because properties may be added to it.
    @Test
    void specificationLimitsSchemeThatIsSentAndNotOneThatIsRead() {
        var schemas = specification().at("/components/schemas");
        var newScheme = schemas.at("/NewScheme");
        var sent = newScheme
                .at("/allOf")
                .valueStream()
                .map(part -> part.at("/properties"))
                .filter(properties -> properties.has("eligibility"))
                .findFirst()
                .orElseThrow();

        assertThat(newScheme.at("/unevaluatedProperties")).hasToString("false");
        assertThat(sent.at("/areas")).hasToString("""
                {"oneOf":[{"allOf":[{"$ref":"#/components/schemas/Areas"}],"unevaluatedProperties":false},{"type":"null"}]}""");
        assertThat(sent.at("/amount/oneOf/0/unevaluatedProperties")).hasToString("false");
        for (var end : List.of("min", "max")) {
            assertThat(sent.at("/amount/oneOf/0/allOf/1/properties/" + end + "/maximum")
                            .asLong())
                    .isEqualTo(Integer.MAX_VALUE);
        }
        assertThat(sent.at("/eligibility/minItems").asInt()).isEqualTo(1);
        assertThat(sent.at("/eligibility/maxItems").asInt()).isEqualTo(100);

        assertThat(sent.at("/origin")).hasToString("""
                {"allOf":[{"$ref":"#/components/schemas/Origin"}],"unevaluatedProperties":false}""");

        for (var held : List.of("sourceType", "checkedBy")) {
            var types = newScheme.at("/allOf").findValue(held).at("/type");
            assertThat(strings(types)).describedAs(held).containsExactlyInAnyOrder("string", "null");
        }

        // A change is described in the same way, but can leave out its origin
        var changed = schemas.at("/ChangedScheme");
        assertThat(changed.at("/unevaluatedProperties")).hasToString("false");
        assertThat(changed.has("required")).isFalse();
        var sentInChange = changed.at("/allOf")
                .valueStream()
                .map(part -> part.at("/properties"))
                .filter(properties -> properties.has("eligibility"))
                .findFirst()
                .orElseThrow();
        for (var property : List.of("areas", "amount", "eligibility")) {
            assertThat(sentInChange.get(property)).isEqualTo(sent.get(property));
        }
        assertThat(sentInChange.at("/origin")).hasToString("""
                {"oneOf":[{"allOf":[{"$ref":"#/components/schemas/Origin"}],"unevaluatedProperties":false},{"type":"null"}]}""");
        for (var held : List.of("sourceType", "checkedBy")) {
            assertThat(strings(changed.at("/allOf").findValue(held).at("/type")))
                    .describedAs(held)
                    .containsExactlyInAnyOrder("string", "null");
        }

        // So is a scheme in a set, which has no origin because the set has one
        var inSet = schemas.at("/SchemeInSet");
        assertThat(inSet.at("/unevaluatedProperties")).hasToString("false");
        var sentInSet = inSet.at("/allOf")
                .valueStream()
                .map(part -> part.at("/properties"))
                .filter(properties -> properties.has("eligibility"))
                .findFirst()
                .orElseThrow();
        assertThat(sentInSet.propertyNames()).containsExactlyInAnyOrder("areas", "amount", "eligibility");

        var set = schemas.at("/ChangeSet");
        assertThat(set.at("/additionalProperties")).hasToString("false");
        assertThat(strings(set.at("/required"))).containsExactlyInAnyOrder("mode", "origin", "changes");
        assertThat(set.at("/properties/origin")).hasToString("""
                {"allOf":[{"$ref":"#/components/schemas/WorkbookOrigin"}],"unevaluatedProperties":false}""");
        assertThat(set.at("/properties/changes/minItems").asInt()).isEqualTo(1);
        assertThat(set.at("/properties/changes/maxItems").asInt()).isEqualTo(1000);
        assertThat(schemas.at("/ChangeSetItem/additionalProperties")).hasToString("false");
        assertThat(strings(schemas.at("/ChangeSetItem/required"))).containsExactly("scheme");

        for (var read :
                List.of("Scheme", "Areas", "Amount", "Origin", "WorkbookOrigin", "ValidatorOrigin", "HandOrigin")) {
            assertThat(schemas.at("/" + read).has("unevaluatedProperties")).isFalse();
            assertThat(schemas.at("/" + read).has("additionalProperties")).isFalse();
        }
    }

    // A value marked @Nullable in the code is described as one that may be missing. This relies on a setting
    // in application.yml, springdoc's java-nullable-property-customizer, which is off unless switched on.
    @Test
    void specificationSaysWhichPropertiesCanHaveNoValue() {
        var schemas = specification().at("/components/schemas");
        var scheme = schemas.at("/Scheme/properties");

        // Always there
        assertThat(scheme.at("/id/type").asString()).isEqualTo("string");
        assertThat(scheme.at("/eligibility/type").asString()).isEqualTo("array");
        assertThat(schemas.at("/Problem/properties/title/type").asString()).isEqualTo("string");

        // May be missing: a text, a date, a number, a yes or no, and a list
        for (var property :
                List.of("whoCanApply", "statusCheckedOn", "matchFundingPercent", "paidInArrears", "sectors")) {
            assertThat(strings(scheme.at("/" + property + "/type")))
                    .describedAs(property)
                    .hasSize(2)
                    .contains("null");
        }
        // May be missing, and is one of a list of values: the list says null too, or it would refuse it
        for (var property : List.of("supportSpeed", "premisesTenure")) {
            assertThat(scheme.at("/" + property + "/enum"))
                    .describedAs(property)
                    .hasSizeGreaterThan(1)
                    .last()
                    .matches(JsonNode::isNull);
        }
        assertThat(scheme.at("/type/enum")).isNotEmpty().noneMatch(JsonNode::isNull);
        assertThat(strings(schemas.at("/Problem/properties/detail/type"))).containsExactlyInAnyOrder("string", "null");
        assertThat(strings(schemas.at("/Amount/properties/min/type"))).containsExactlyInAnyOrder("integer", "null");
        assertThat(strings(schemas.at("/Areas/properties/regions/type"))).containsExactlyInAnyOrder("array", "null");

        // May be missing, and has a format of its own: that format, or nothing
        for (var property : Map.of("areas", "Areas", "amount", "Amount").entrySet()) {
            assertThat(scheme.at("/" + property.getKey() + "/oneOf").toString())
                    .isEqualTo("""
                            [{"$ref":"#/components/schemas/%s"},{"type":"null"}]""".formatted(property.getValue()));
        }

        // Every property is one or the other, so a new one cannot be added without saying which.
        var required = strings(schemas.at("/Scheme/required"));
        for (Map.Entry<String, JsonNode> property : scheme.properties()) {
            boolean canBeMissing = property.getValue().has("oneOf")
                    || strings(property.getValue().path("type")).contains("null");
            assertThat(canBeMissing)
                    .describedAs(property.getKey() + " is required, or may be missing, but not both or neither")
                    .isNotEqualTo(required.contains(property.getKey()));
        }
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
