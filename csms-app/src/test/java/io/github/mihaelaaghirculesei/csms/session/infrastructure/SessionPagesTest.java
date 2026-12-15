package io.github.mihaelaaghirculesei.csms.session.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SessionPagesTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private PlatformTransactionManager transactionManager;

  /**
   * The test tables are too small for the planner to prefer an index, so sequential scans are
   * turned off: what is left shows that the index can serve the filter and the order alone, with no
   * sort of the rows of the station.
   */
  @Test
  void readsAPageOfAStationAsOneRangeScanOfItsIndex() {
    List<String> plan =
        new TransactionTemplate(transactionManager)
            .execute(status -> {
              jdbc.sql("set local enable_seqscan = off").update();
              return jdbc.sql("explain " + SessionPages.sql(true, true, null))
                  .param("before", 1000)
                  .param("stationId", "CP-PLAN")
                  .param("limit", 21)
                  .query(String.class)
                  .list();
            });

    assertThat(String.join("\n", plan))
        .contains("Index Scan Backward using charging_session_station_newest")
        .doesNotContain("Sort");
  }
}
