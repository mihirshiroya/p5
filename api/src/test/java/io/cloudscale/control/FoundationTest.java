package io.cloudscale.control;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.core.ApplicationModules;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:foundation;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
class FoundationTest {
    @Test void boundaries() { ApplicationModules.of(CloudScale.class).verify(); }

    @Test void isolateDependencies() {
        var classes = new ClassFileImporter().importPackages("io.cloudscale");
        noClasses().that().resideInAPackage("io.cloudscale.analytics..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "io.cloudscale.control..", "org.springframework..", "io.fabric8..")
            .check(classes);
        noClasses().that().resideInAPackage("io.cloudscale.control..")
            .should().dependOnClassesThat().resideInAnyPackage("io.fabric8..", "ai.cloudscale.agent..")
            .check(classes);
    }

    @Test void migration(@Autowired JdbcClient jdbc) {
        assertThat(jdbc.sql("select count(*) from organization").query(Integer.class).single()).isZero();
    }
}
