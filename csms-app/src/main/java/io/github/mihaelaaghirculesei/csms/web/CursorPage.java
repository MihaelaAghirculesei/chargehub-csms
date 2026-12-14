package io.github.mihaelaaghirculesei.csms.web;

import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * One page of a list, see docs/adr/0028.
 *
 * @param nextCursor what to pass as {@code cursor} for the next page, null on the last page
 */
public record CursorPage<T>(List<T> items, @Nullable String nextCursor) {

  public CursorPage {
    items = List.copyOf(items);
  }

  /**
   * The page out of rows fetched with {@link PageQuery#fetchLimit()}, in the order of the list.
   *
   * @param key the sort key of a row, which the cursor of the next page starts after
   */
  public static <T> CursorPage<T> of(List<T> rows, PageQuery query, Function<T, String> key) {
    if (rows.size() <= query.limit()) {
      return new CursorPage<>(rows, null);
    }
    List<T> items = rows.subList(0, query.limit());
    return new CursorPage<>(items, PageQuery.encode(key.apply(items.getLast())));
  }
}
