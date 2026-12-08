package io.github.mihaelaaghirculesei.csms;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * Runs module listeners on their own thread, a virtual one, after the commit that raised the event.
 * The charge point gets its answer without waiting for them, and a listener that fails stays
 * outstanding in the event publication registry (docs/adr/0022).
 */
@Configuration(proxyBeanMethods = false)
@EnableAsync
class AsyncConfiguration {}
