package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentProvider;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WebhookProperties.class)
class SimulatorConfiguration implements WebMvcConfigurer {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  WebhookSender webhookSender(WebhookProperties properties, JsonMapper json, Clock clock) {
    return new WebhookSender(properties, json, clock);
  }

  @Bean
  PaymentProvider paymentProvider(Clock clock, WebhookSender webhooks) {
    return new PaymentProvider(clock, webhooks::send);
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(new ApiKeyInterceptor()).addPathPatterns("/v1/**");
  }
}
