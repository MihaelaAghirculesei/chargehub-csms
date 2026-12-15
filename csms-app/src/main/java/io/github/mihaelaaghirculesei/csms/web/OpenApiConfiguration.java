package io.github.mihaelaaghirculesei.csms.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The OpenAPI document of the API, which docs/api/openapi.yaml keeps as the contract. */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

  private static final String BEARER = "bearer";

  @Bean
  OpenAPI openApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("ChargeHub CSMS API")
                .version("1")
                .description("The REST API of the ChargeHub central system, see docs/adr/0028."))
        // Relative, so the document does not depend on the host or port that served it.
        .servers(List.of(new Server().url("/")))
        // Every operation of the API needs an access token, see docs/adr/0029.
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("An access token of the chargehub realm of Keycloak")))
        .addSecurityItem(new SecurityRequirement().addList(BEARER));
  }

  /**
   * Makes every property that cannot be null required. Code here is null-marked, so a property is
   * nullable only when it says so with {@code @Nullable}, and springdoc already writes that.
   * Without this a generated client would treat every field as optional.
   */
  @Bean
  @SuppressWarnings("rawtypes")
  GlobalOpenApiCustomizer requireWhatCannotBeNull() {
    return openApi -> {
      if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
        return;
      }
      Map<String, Schema> schemas = openApi.getComponents().getSchemas();
      schemas.values().forEach(OpenApiConfiguration::requireNonNull);
      describeProblemExtensions(schemas.get("ProblemDetail"));
    };
  }

  // Spring writes the extension members of a problem next to the standard ones, as RFC 9457
  // asks, not inside a "properties" field as the class suggests.
  private static void describeProblemExtensions(@Nullable Schema<?> problem) {
    if (problem != null && problem.getProperties() != null) {
      problem.getProperties().remove("properties");
      problem.setAdditionalProperties(true);
    }
  }

  @SuppressWarnings("rawtypes")
  private static void requireNonNull(Schema<?> schema) {
    Map<String, Schema> properties = schema.getProperties();
    if (properties == null) {
      return;
    }
    List<String> required =
        properties.entrySet().stream()
            .filter(property -> !admitsNull(property.getValue()))
            .map(Map.Entry::getKey)
            .sorted()
            .toList();
    schema.setRequired(required.isEmpty() ? null : required);
  }

  // springdoc writes a nullable property as a type that includes "null", or, for a reference to
  // another schema, as a choice between that schema and null.
  @SuppressWarnings("rawtypes")
  private static boolean admitsNull(Schema<?> property) {
    Set<String> types = property.getTypes();
    if ((types != null && types.contains("null")) || Boolean.TRUE.equals(property.getNullable())) {
      return true;
    }
    List<Schema> choices = property.getOneOf() != null ? property.getOneOf() : property.getAnyOf();
    return choices != null && choices.stream().anyMatch(OpenApiConfiguration::admitsNull);
  }
}
