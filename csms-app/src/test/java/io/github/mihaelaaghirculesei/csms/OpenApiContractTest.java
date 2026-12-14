package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Keeps the API and its committed contract, docs/api/openapi.yaml, in step. A change to the API
 * fails here until the contract is updated too, so every change shows up in review, and CI checks
 * it for breaking changes.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class OpenApiContractTest {

  private static final Path GENERATED = Path.of("build", "openapi", "openapi.yaml");

  @Autowired private RestTestClient client;

  @Test
  void apiMatchesTheCommittedContract() throws IOException {
    byte[] body =
        client
            .get()
            .uri("/v3/api-docs.yaml")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody()
            .returnResult()
            .getResponseBody();
    assertThat(body).isNotNull();
    String generated = new String(body, StandardCharsets.UTF_8);
    // Written in every case, so updating the contract is a copy of this file.
    Files.createDirectories(GENERATED.getParent());
    Files.writeString(GENERATED, generated);

    Path contract = Path.of(System.getProperty("chargehub.openapi-file"));
    String committed = Files.readString(contract);
    assertThat(generated)
        .as(
            "The API differs from %s. If the change is intended, run: cp csms-app/%s %s",
            "docs/api/openapi.yaml",
            GENERATED.toString().replace('\\', '/'),
            "docs/api/openapi.yaml")
        .isEqualTo(committed.replace("\r\n", "\n"));
  }
}
