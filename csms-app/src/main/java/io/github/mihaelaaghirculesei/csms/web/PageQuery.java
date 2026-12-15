package io.github.mihaelaaghirculesei.csms.web;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Which page of a list a client asks for, see docs/adr/0028.
 *
 * @param after the sort key of the last item of the previous page, null for the first page
 * @param limit how many items the page holds at most
 */
public record PageQuery(@Nullable String after, int limit) {

  public static final int DEFAULT_LIMIT = 20;
  public static final int MAX_LIMIT = 100;

  private static final String NOT_OUR_CURSOR = "The cursor is not one this API gave out";

  public PageQuery {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw badRequest("The limit must be between 1 and " + MAX_LIMIT + ", got " + limit);
    }
  }

  /** The page a client asks for with the cursor it was given, or none for the first page. */
  public static PageQuery of(@Nullable String cursor, int limit) {
    return new PageQuery(cursor == null ? null : decode(cursor), limit);
  }

  /**
   * {@link #after()} as a number, for a list ordered by a whole number such as a transaction id.
   */
  public @Nullable Integer afterAsInt() {
    String key = after;
    if (key == null) {
      return null;
    }
    try {
      return Integer.valueOf(key);
    } catch (NumberFormatException notANumber) {
      throw badRequest(NOT_OUR_CURSOR);
    }
  }

  /** One row more than the page, which tells whether another page follows. */
  public Limit fetchLimit() {
    return Limit.of(limit + 1);
  }

  static String encode(String key) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(key.getBytes(StandardCharsets.UTF_8));
  }

  private static String decode(String cursor) {
    try {
      String key = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
      // No page ends on an empty key, so no cursor given out holds one.
      if (!key.isEmpty()) {
        return key;
      }
    } catch (IllegalArgumentException notBase64) {
      // Answered below like any other cursor this API did not give out.
    }
    throw badRequest(NOT_OUR_CURSOR);
  }

  private static ResponseStatusException badRequest(String detail) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
  }
}
