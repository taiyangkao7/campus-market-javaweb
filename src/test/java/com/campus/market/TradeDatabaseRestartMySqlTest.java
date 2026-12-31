package com.campus.market;

import java.nio.file.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import static org.assertj.core.api.Assertions.*;

/** Same real HTTP workflow, now with an owned MySQL process stopped and restarted twice. */
@EnabledIfSystemProperty(named="b.db.restart.mysql",matches="true")
class TradeDatabaseRestartMySqlTest extends TradeHttpAcceptance {
    PrivateMySqlInstance database;
    @BeforeEach void startOwnedDatabase() throws Exception {
        Files.createDirectories(reportDirectory());
        Files.deleteIfExists(reportDirectory().resolve("result.json"));
        Files.deleteIfExists(reportDirectory().resolve("process-evidence.json"));
        if(!"root".equals(username) || !password.isEmpty())
            throw new IllegalStateException("请通过verify-trade-db-restart.ps1执行，工具会临时设置独立实例凭据。");
        String binaries=System.getenv("B_RESTART_MYSQL_BIN");
        assertThat(binaries).as("B_RESTART_MYSQL_BIN is required").isNotBlank();
        database=createDatabase(Path.of(binaries),reportDirectory());database.initializeAndStart();
    }
    PrivateMySqlInstance createDatabase(Path binaries,Path reports) throws Exception {return new PrivateMySqlInstance(binaries,reports);}
    @Override String databaseUrl() {
        String url="jdbc:mysql://127.0.0.1:"+database.port()+"/"+TradeHttpDatabaseGuard.SCHEMA+"?connectionTimeZone=Asia/Shanghai";
        TradeHttpDatabaseGuard.validate(url,url);return url;
    }
    @Override void restart() throws Exception {
        app.close();app=null;database.restart();open();
    }
    @Override void configureApplication(SpringApplication application) {
        // Windows PowerShell 5.1 removes empty environment values; supply only this private instance's blank bootstrap password in memory.
        application.addInitializers(context->context.getEnvironment().getPropertySources().addFirst(
            new MapPropertySource("owned-mysql-bootstrap",Map.of("DB_USERNAME","root","DB_PASSWORD",""))));
    }
    @Override Path reportDirectory() {return Path.of("target","trade-db-restart");}
    @Override int databaseRestarts() {return database==null?0:database.restarts();}
    @Override List<Long> databaseProcessIds() {return database==null?List.of():database.processIds();}
    @AfterEach void stopOwnedDatabase() throws Exception {
        if(database!=null) {
            Throwable failure=null;
            try {database.close();assertThat(database.stopped()).isTrue();assertThat(database.dataRemoved()).isTrue();}
            catch(Exception|AssertionError error) {failure=error;}
            try {
                var lifecycle=database.lifecycleEvidence();
                DatabaseRestartEvidence.write(reportDirectory().resolve("result.json"),json,lifecycle,
                    Boolean.TRUE.equals(lifecycle.get("allTrackedProcessesStopped")),database.dataRemoved(),database.asciiRuntimePaths(),failure);
            } catch(Exception|AssertionError evidenceFailure) {
                if(failure==null) failure=evidenceFailure;else failure.addSuppressed(evidenceFailure);
            }
            if(failure instanceof Exception exception) throw exception;
            if(failure instanceof Error error) throw error;
        }
    }
}
