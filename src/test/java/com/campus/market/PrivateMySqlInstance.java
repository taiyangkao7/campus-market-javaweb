package com.campus.market;

import java.io.IOException;
import java.net.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;

/** Owns one private data directory and every tracked launcher/service generation. */
final class PrivateMySqlInstance implements AutoCloseable {
    private final Path bin,runRoot,work,data,pidFile,initializeOptions,serverOptions;
    private final int port;
    @FunctionalInterface interface Starter {Process start(ProcessBuilder builder) throws IOException;}
    private final Starter starter;
    private Process server,initializing;
    private OwnedProcessTree serverTree,initializationTree;
    private final List<OwnedProcessTree> generations=new ArrayList<>();
    private final List<Map<String,Object>> serviceEvidence=new ArrayList<>();
    private long servicePid;
    private boolean portClosed;
    private String cleanupFailure;
    private boolean ready;
    private final List<Long> processIds=new ArrayList<>();
    private int restarts;
    private final boolean windows=System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");

    PrivateMySqlInstance(Path binaryDirectory,Path reports) throws IOException {
        this(binaryDirectory,reports,ProcessBuilder::start);
    }
    PrivateMySqlInstance(Path binaryDirectory,Path reports,Starter starter) throws IOException {
        this.starter=Objects.requireNonNull(starter);
        bin=binaryDirectory.toRealPath();
        Path executable=executable();
        if(!Files.isRegularFile(executable) || !Files.isExecutable(executable))
            throw new IllegalArgumentException("未找到可执行的mysqld，请指定独立测试所用MySQL程序目录。");
        PrivateMySqlPaths.requireAscii(bin.toString());
        Files.createDirectories(reports);
        runRoot=Files.createTempDirectory(reports.toAbsolutePath(),"mysql-logs-").toRealPath();
        // MySQL sees only ASCII runtime paths; Java can still write reports in the member's project path.
        String configuredRoot=System.getenv("B_RESTART_TEMP_ROOT");
        Path parent=Path.of(configuredRoot==null || configuredRoot.isBlank()?System.getProperty("java.io.tmpdir"):configuredRoot);
        if(!parent.isAbsolute()) throw new IllegalArgumentException("独立MySQL临时根目录必须是绝对路径。");
        try(var listener=new java.net.ServerSocket(0,0,InetAddress.getByName("127.0.0.1"))) {port=listener.getLocalPort();}
        work=PrivateMySqlPaths.createWorkDirectory(parent);
        data=work.resolve("data");pidFile=data.resolve("server.pid");
        initializeOptions=work.resolve("initialize.ini");serverOptions=work.resolve("server.ini");
        try {
            Files.createDirectory(data);
            String directories=PrivateMySqlPaths.directoryOptions(bin,data);
            String platform=!windows && "root".equals(System.getProperty("user.name"))?"user=root\n":"";
            if(!windows) platform+="innodb-use-native-aio=0\n";
            Files.writeString(initializeOptions,directories+platform);
            Files.writeString(serverOptions,directories+platform+"bind-address=127.0.0.1\nport="+port
                +"\nmysqlx=0\npid-file="+PrivateMySqlPaths.optionPath(pidFile.toString())
                +"\nskip-log-bin\ninnodb-buffer-pool-size=64M\n"
                +(!windows?"socket=\"\"\n":""));
        } catch(IOException|RuntimeException failure) {
            try {OwnedRuntimeDirectory.remove(work,()->true,Duration.ofSeconds(2));}
            catch(Exception cleanup) {failure.addSuppressed(cleanup);}throw failure;
        }
    }
    private Path executable() {return bin.resolve(windows?"mysqld.exe":"mysqld");}
    private List<String> arguments(Path options) {
        // defaults-file must be first. ProcessBuilder handles argument boundaries; quotes belong only in the option-file values.
        return new ArrayList<>(List.of(executable().toString(),"--defaults-file="+options.toString().replace('\\','/')));
    }
    void initializeAndStart() throws Exception {
        try(var files=Files.list(data)) {assertThat(files.toList()).isEmpty();}
        var arguments=arguments(initializeOptions);arguments.add("--initialize-insecure");arguments.add("--console");
        initializing=new ProcessBuilder(arguments).redirectErrorStream(true)
            .redirectOutput(runRoot.resolve("initialize.log").toFile()).start();
        initializationTree=new OwnedProcessTree(initializing);generations.add(initializationTree);
        if(!initializationTree.awaitStopped(Duration.ofSeconds(45))) {
            initializationTree.terminate(Duration.ofSeconds(10));
            throw new IllegalStateException("独立MySQL初始化超时，查看本轮initialize.log。");
        }
        assertThat(initializing.exitValue()).as("private MySQL initialization; inspect initialize.log").isZero();
        start();
        try(var connection=connection();var statement=connection.createStatement()) {
            statement.execute("CREATE DATABASE "+TradeHttpDatabaseGuard.SCHEMA+" CHARACTER SET utf8mb4");
        }
    }
    private void start() throws Exception {
        if(server!=null) throw new IllegalStateException("Owned MySQL process already exists");
        ready=false;
        var arguments=arguments(serverOptions);arguments.add("--console");
        var builder=new ProcessBuilder(arguments).redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(runRoot.resolve("server.log").toFile()));
        server=starter.start(builder);
        serverTree=new OwnedProcessTree(server);generations.add(serverTree);
        long deadline=System.nanoTime()+Duration.ofSeconds(20).toNanos();
        while(System.nanoTime()<deadline) {
            try(var connection=connection()) {
                var evidence=verifyOwnership(connection);
                servicePid=((Number)evidence.get("servicePid")).longValue();
                assertThat(processIds).as("actual service PIDs for three starts").doesNotContain(servicePid);
                processIds.add(servicePid);serviceEvidence.add(evidence);ready=true;portClosed=false;
                return;
            } catch(SQLException|IOException failure) {
                if(serverTree.stopped()) throw new IllegalStateException("独立MySQL启动失败，查看本轮server.log。",failure);
                Thread.sleep(100);
            }
        }
        throw new IllegalStateException("独立MySQL未在规定时间内就绪。");
    }
    Connection connection() throws SQLException {
        return DriverManager.getConnection("jdbc:mysql://127.0.0.1:"+port+"/?connectTimeout=1000&socketTimeout=2000","root","");
    }
    private Map<String,Object> verifyOwnership(Connection connection) throws SQLException,IOException {
        if(serverTree==null) throw new IllegalStateException("本轮服务进程树尚未建立。");
        try(var statement=connection.createStatement();var row=statement.executeQuery("SELECT @@datadir,@@pid_file,VERSION(),@@innodb_redo_log_capacity")) {
            assertThat(row.next()).isTrue();
            assertThat(Path.of(row.getString(1)).toRealPath()).as("owned data directory").isEqualTo(data);
            assertThat(Path.of(row.getString(2)).toAbsolutePath().normalize()).as("owned PID path").isEqualTo(pidFile);
            assertThat(row.getString(3)).startsWith("8.0.");
            assertThat(row.getLong(4)).as("same default redo capacity at initialization and every start").isEqualTo(104857600L);
            final long actual;
            try {actual=Long.parseLong(Files.readString(pidFile).trim());}
            catch(NumberFormatException failure) {throw new IOException("本轮PID文件尚未写完整。",failure);}
            var evidence=serverTree.requireService(actual,executable(),"--defaults-file="+serverOptions.toString().replace('\\','/'));
            evidence.put("dataDirectoryVerified",true);evidence.put("pidFileVerified",true);
            return evidence;
        }
    }
    void restart() throws Exception {
        stop();start();restarts++;
    }
    private void stop() throws Exception {
        if(serverTree==null) return;
        if(!ready) {serverTree.terminate(Duration.ofSeconds(15));server=null;serverTree=null;return;}
        if(!serverTree.stopped()) {
            // Verify and shut down using the SAME connection; never target an unrelated replacement listener.
            try(var connection=connection()) {
                var evidence=verifyOwnership(connection);
                assertThat(((Number)evidence.get("servicePid")).longValue()).as("same owned live service").isEqualTo(servicePid);
                try(var statement=connection.createStatement()) {statement.execute("SHUTDOWN");}
            } catch(SQLException expectedDisconnect) {
                if(expectedDisconnect.getSQLState()==null || !expectedDisconnect.getSQLState().startsWith("08")) throw expectedDisconnect;
            }
            if(!serverTree.awaitStopped(Duration.ofSeconds(25))) throw new IllegalStateException("本轮MySQL服务及启动进程未正常全部停止。");
        }
        assertThat(serverTree.launcherExitValue()).as("graceful private MySQL launcher shutdown").isZero();
        server=null;serverTree=null;ready=false;
    }
    int port() {return port;}
    int restarts() {return restarts;}
    List<Long> processIds() {return List.copyOf(processIds);}
    boolean stopped() {return generations.stream().allMatch(OwnedProcessTree::stopped)
        && (server==null || !server.isAlive()) && (initializing==null || !initializing.isAlive());}
    boolean dataRemoved() {return Files.notExists(work);}
    boolean asciiRuntimePaths() {return PrivateMySqlPaths.ascii(work.toString()) && PrivateMySqlPaths.ascii(data.toString());}
    Map<String,Object> lifecycleEvidence() {
        var result=new LinkedHashMap<String,Object>();
        result.put("serviceProcesses",List.copyOf(serviceEvidence));
        result.put("trackedProcessGenerations",generations.stream().map(tree->Map.of("launcherPid",tree.launcherPid(),"trackedPids",tree.trackedPids())).toList());
        boolean allStopped=false;
        try {allStopped=stopped();} catch(RuntimeException failure) {result.put("processIdentityCheckFailure",failure.getMessage());}
        result.put("allTrackedProcessesStopped",allStopped);result.put("listenerClosed",portClosed);
        result.put("runtimeDirectoryRemoved",dataRemoved());
        if(cleanupFailure!=null) result.put("cleanupFailure",cleanupFailure);
        return result;
    }
    private boolean listenerClosed() {
        try(var socket=new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1",port),250);return false;
        } catch(ConnectException refused) {return true;}
        catch(IOException failure) {throw new IllegalStateException("无法确认本轮临时数据库端口已关闭。",failure);}
    }
    private boolean fullyStopped() {portClosed=stopped() && listenerClosed();return portClosed;}
    @Override public void close() throws Exception {
        boolean interrupted=Thread.interrupted();Throwable failure=null;
        try {
            try {stop();} catch(Exception|AssertionError error) {failure=error;}
            try {
                Exception terminationFailure=null;
                for(OwnedProcessTree tree:generations) {
                    try {tree.terminate(Duration.ofSeconds(15));}
                    catch(Exception error) {if(terminationFailure==null) terminationFailure=error;else terminationFailure.addSuppressed(error);}
                }
                if(terminationFailure!=null) throw terminationFailure;
                if(!fullyStopped()) throw new IllegalStateException("本轮进程或端口仍存活，临时数据保留。");
                OwnedRuntimeDirectory.remove(work,this::fullyStopped,Duration.ofSeconds(15));
                assertThat(dataRemoved()).as("owned runtime directory removed after process exit").isTrue();
            } catch(Exception|AssertionError error) {
                cleanupFailure=error.getClass().getSimpleName()+": "+error.getMessage();
                if(failure==null) failure=error;else failure.addSuppressed(error);
            }
        } finally {
            generations.forEach(OwnedProcessTree::close);
            if(interrupted) Thread.currentThread().interrupt();
        }
        if(failure instanceof Exception exception) throw exception;
        if(failure instanceof Error error) throw error;
    }
}
