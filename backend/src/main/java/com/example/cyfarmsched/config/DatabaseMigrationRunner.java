package com.example.cyfarmsched.config;

import com.example.cyfarmsched.logger.AppLogger;
import org.slf4j.Logger;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Applies pending SQL migrations on startup. Failures propagate as an exception
 * so the application does NOT become ready (health check fails), and on restart
 * the same migration is re-attempted. Each migration runs as a single transaction;
 * if it fails the version row is not inserted, so re-runs are safe. The INSERT
 * into schema_migrations uses INSERT IGNORE so a crash between script success and
 * version insert does not produce duplicate-version errors on retry.
 */
@Component
public class DatabaseMigrationRunner implements ApplicationRunner {

    private static final Logger log = AppLogger.getLogger(DatabaseMigrationRunner.class);
    private static final Pattern VERSION_PATTERN = Pattern.compile("V(\\d+)__.*\\.sql");

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;

    public DatabaseMigrationRunner(DataSource dataSource, JdbcTemplate jdbc) {
        this.dataSource = dataSource;
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS schema_migrations (
                  version VARCHAR(40) PRIMARY KEY,
                  applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                  success TINYINT NOT NULL DEFAULT 1
                )
                """);

        Set<String> applied = fetchAppliedVersions();
        List<MigrationFile> pending = discoverMigrations().stream()
                .filter(m -> !applied.contains(m.version))
                .sorted(Comparator.comparingInt(m -> m.order))
                .toList();

        if (pending.isEmpty()) {
            log.info("数据库已是最新版本");
            return;
        }

        for (MigrationFile m : pending) {
            log.info("应用数据库迁移 {}...", m.version);
            // Run the migration script inside a single transaction. ScriptUtils splits
            // on ';' and executes each statement; we wrap the whole thing so a failure
            // rolls back partial DDL/DML.
            try (Connection conn = dataSource.getConnection()) {
                boolean oldAutoCommit = conn.getAutoCommit();
                conn.setAutoCommit(false);
                try {
                    ScriptUtils.executeSqlScript(conn, m.resource);
                    // Record success (INSERT IGNORE is idempotent on restart)
                    try (var ps = conn.prepareStatement(
                            "INSERT IGNORE INTO schema_migrations (version, success) VALUES (?, 1)")) {
                        ps.setString(1, m.version);
                        ps.executeUpdate();
                    }
                    conn.commit();
                    log.info("迁移 {} 完成", m.version);
                } catch (Exception e) {
                    conn.rollback();
                    log.error("迁移 {} 失败，应用将不会就绪: {}", m.version, e.getMessage());
                    throw e;
                } finally {
                    conn.setAutoCommit(oldAutoCommit);
                }
            }
        }
    }

    private Set<String> fetchAppliedVersions() {
        Set<String> versions = new HashSet<>();
        jdbc.query("SELECT version FROM schema_migrations WHERE success = 1", rs -> {
            while (rs.next()) {
                versions.add(rs.getString(1));
            }
        });
        return versions;
    }

    private List<MigrationFile> discoverMigrations() throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources("classpath:db/migration/V*.sql");
        List<MigrationFile> files = new ArrayList<>();
        for (Resource r : resources) {
            String filename = r.getFilename();
            if (filename == null) continue;
            Matcher matcher = VERSION_PATTERN.matcher(filename);
            if (!matcher.matches()) continue;
            int order = Integer.parseInt(matcher.group(1));
            String version = "V" + order;
            files.add(new MigrationFile(version, order, r));
        }
        return files;
    }

    private record MigrationFile(String version, int order, Resource resource) {
    }
}
