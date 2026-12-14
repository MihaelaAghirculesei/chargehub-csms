package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentProvider;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class SimulatorConfiguration implements WebMvcConfigurer {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  PaymentProvider paymentProvider(Clock clock) {
    return new PaymentProvider(clock, event -> {});
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(new ApiKeyInterceptor()).addPathPatterns("/v1/**");
  }
}
