package dev.archit.booking;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration
@Profile("demo")
class DemoData {
    @Bean
    ApplicationRunner loadDemoSlots(JdbcClient jdbc) {
        return args -> jdbc.sql("""
            INSERT INTO appointment_slot (starts_at, ends_at)
            SELECT starts_at, starts_at + interval '30 minutes'
            FROM (
                SELECT (date_trunc('day', now() AT TIME ZONE 'UTC')
                        + interval '1 day' + hour * interval '1 hour') AT TIME ZONE 'UTC' AS starts_at
                FROM generate_series(9, 11) AS hour
            ) AS demo
            ON CONFLICT (starts_at) DO NOTHING
            """).update();
    }
}
