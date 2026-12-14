package yalla.queue;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class QueueConfig {

    @Bean
    Backoff jobBackoff() {
        return Backoff.standard();
    }
}
