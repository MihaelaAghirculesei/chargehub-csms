package io.github.mihaelaaghirculesei.csms.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class CursorPageTest {

  private static final PageQuery TWO_A_PAGE = PageQuery.of(null, 2);

  @Test
  void hasNoNextCursorWhenNoRowIsLeft() {
    CursorPage<String> page = CursorPage.of(List.of("a", "b"), TWO_A_PAGE, Function.identity());

    assertThat(page.items()).containsExactly("a", "b");
    assertThat(page.nextCursor()).isNull();
  }

  @Test
  void dropsTheExtraRowAndContinuesAfterTheLastItem() {
    CursorPage<String> page =
        CursorPage.of(List.of("a", "b", "c"), TWO_A_PAGE, Function.identity());

    assertThat(page.items()).containsExactly("a", "b");
    assertThat(page.nextCursor()).isNotNull();
    assertThat(PageQuery.of(page.nextCursor(), 2).after()).isEqualTo("b");
  }

  @Test
  void canBeEmpty() {
    assertThat(CursorPage.of(List.<String>of(), TWO_A_PAGE, Function.identity()))
        .isEqualTo(new CursorPage<>(List.of(), null));
  }
}
