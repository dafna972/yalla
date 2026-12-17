package yalla.channel.calendar;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the Family calendar channel to the in-memory simulator (ADR 0007). Stage 2 replaces the
 * {@link CalendarApi} bean with the real client, and nothing else changes.
 */
@Configuration
public class CalendarConfig {

    @Bean
    CalendarApi calendarApi() {
        return new CalendarSimulator();
    }

    @Bean
    CalendarChannel calendarChannel(CalendarApi api, @Value("${yalla.calendar-id:family}") String calendarId) {
        return new CalendarChannel(api, calendarId);
    }
}
