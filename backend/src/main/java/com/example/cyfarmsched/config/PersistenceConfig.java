package com.example.cyfarmsched.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
public class PersistenceConfig {

    /** 供 SchemaMigrator 逐版本事务化迁移使用（每个版本独立提交/回滚）。 */
    @Bean
    TransactionTemplate migrationTransactionTemplate(PlatformTransactionManager txManager) {
        return new TransactionTemplate(txManager);
    }
}
