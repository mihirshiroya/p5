package io.cloudscale.control;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.core.ApplicationModules;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:foundation;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
class FoundationTest {
    @Test void boundaries() { ApplicationModules.of(CloudScale.class).verify(); }

    @Test void migration(@Autowired JdbcClient jdbc) {
        assertThat(jdbc.sql("select count(*) from organization").query(Integer.class).single()).isZero();
    }
}
