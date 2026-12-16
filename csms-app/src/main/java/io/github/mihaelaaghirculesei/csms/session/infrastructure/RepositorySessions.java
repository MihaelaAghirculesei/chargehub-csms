package io.github.mihaelaaghirculesei.csms.session.infrastructure;

import io.github.mihaelaaghirculesei.csms.session.SessionSnapshot;
import io.github.mihaelaaghirculesei.csms.session.Sessions;
import io.github.mihaelaaghirculesei.csms.session.domain.SessionRepository;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class RepositorySessions implements Sessions {

  private final SessionRepository sessions;

  RepositorySessions(SessionRepository sessions) {
    this.sessions = sessions;
  }

  @Override
  public Optional<SessionSnapshot> find(int transactionId) {
    return sessions
        .findById(transactionId)
        .map(session ->
            new SessionSnapshot(
                session.transactionId(),
                session.start().stationId(),
                session.start().connectorId(),
                session.isOpen()));
  }
}
