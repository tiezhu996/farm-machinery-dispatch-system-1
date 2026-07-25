package com.example.cyfarmsched.migration;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ApplicationArguments;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** 启动时先执行 schema 迁移，再按需播种演示数据。 */
@Component
@Order(1)
public class MigrationRunner implements ApplicationRunner {

    private final SchemaMigrator migrator;
    private final DemoSeeder seeder;

    public MigrationRunner(SchemaMigrator migrator, DemoSeeder seeder) {
        this.migrator = migrator;
        this.seeder = seeder;
    }

    @Override
    public void run(ApplicationArguments args) {
        migrator.migrate();
        seeder.seedIfEmpty();
    }
}
