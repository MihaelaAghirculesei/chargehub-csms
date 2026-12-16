package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param staleAfter a command still pending after this long is shown as timed out. Longer than the
 *     OCPP call timeout, so it only matters when a restart lost the answer (docs/adr/0030).
 */
@ConfigurationProperties("chargehub.commands")
record CommandProperties(@DefaultValue("2m") Duration staleAfter) {

  CommandProperties {
    if (!staleAfter.isPositive()) {
      throw new IllegalArgumentException("chargehub.commands.stale-after must be positive");
    }
  }
}
