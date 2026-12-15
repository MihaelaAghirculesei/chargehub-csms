package io.github.mihaelaaghirculesei.csms.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class PageQueryTest {

  @Test
  void startsAtTheFirstPageWithoutACursor() {
    assertThat(PageQuery.of(null, 20).after()).isNull();
  }

  @Test
  void startsAfterTheKeyItsCursorHolds() {
    assertThat(PageQuery.of(PageQuery.encode("CP/ä 1"), 20).after()).isEqualTo("CP/ä 1");
  }

  @Test
  void readsANumericKey() {
    assertThat(PageQuery.of(PageQuery.encode("1207"), 20).afterAsInt()).isEqualTo(1207);
    assertThat(PageQuery.of(null, 20).afterAsInt()).isNull();
  }

  @Test
  void refusesANumericKeyThatIsNotANumber() {
    PageQuery query = PageQuery.of(PageQuery.encode("CP-1"), 20);

    assertThatThrownBy(query::afterAsInt)
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
  }

  @Test
  void fetchesOneRowMoreThanThePage() {
    assertThat(PageQuery.of(null, 20).fetchLimit().max()).isEqualTo(21);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, 101})
  void refusesALimitOutOfRange(int limit) {
    assertThatThrownBy(() -> PageQuery.of(null, limit))
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
  }

  @Test
  void acceptsTheLimitsOfTheRange() {
    assertThat(PageQuery.of(null, 1).limit()).isEqualTo(1);
    assertThat(PageQuery.of(null, 100).limit()).isEqualTo(100);
  }

  @ParameterizedTest
  @ValueSource(strings = {"not base64!", "", "a"})
  void refusesACursorItDidNotGiveOut(String cursor) {
    assertThatThrownBy(() -> PageQuery.of(cursor, 20))
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
  }
}
