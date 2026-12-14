package io.github.mihaelaaghirculesei.csms;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class OpenApiDocumentationTest {

  @Autowired private RestTestClient client;

  @Test
  void publishesOpenApiDocument() {
    client
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.openapi")
        .isEqualTo("3.1.0")
        .jsonPath("$.info.title")
        .exists();
  }

  @Test
  void describesTheStationsWithJsonBodiesAndProblemsForErrors() {
    client
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectBody()
        .jsonPath("$.paths['/api/v1/stations'].get.operationId")
        .isEqualTo("listStations")
        .jsonPath("$.paths['/api/v1/stations'].get.parameters[?(@.name == 'limit')].schema.type")
        .isEqualTo(List.of("integer"))
        .jsonPath("$.paths['/api/v1/stations'].get.responses['200'].content['application/json']")
        .exists()
        .jsonPath(
            "$.paths['/api/v1/stations'].get.responses['400'].content['application/problem+json']")
        .exists()
        .jsonPath("$.paths['/api/v1/stations/{id}'].get.operationId")
        .isEqualTo("getStation")
        .jsonPath(
            "$.paths['/api/v1/stations/{id}'].get.responses['404'].content['application/problem+json']")
        .exists();
  }

  @Test
  void servesSwaggerUi() {
    client.get().uri("/swagger-ui/index.html").exchange().expectStatus().isOk();
  }
}
