package com.campus.market;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** Tracks only a ProcessBuilder child and descendants observed while their ancestry is intact. */
final class OwnedProcessTree implements AutoCloseable {
    private record Identity(ProcessHandle handle, Instant started, long observedParent) {
        boolean alive() {
            if(!handle.isAlive()) return false;
            Instant current=handle.info().startInstant().orElse(null);
            if(current==null) {
                if(!handle.isAlive()) return false;
                throw new IllegalStateException("无法确认本轮进程启动时间，保留临时目录供排查："+handle.pid());
            }
            return started.equals(current);
        }
    }
    private final Process launcher;
    private final Map<Long,Identity> known=new LinkedHashMap<>();
    private final ScheduledExecutorService watcher;
    private RuntimeException observationFailure;
    private boolean closed;

    OwnedProcessTree(Process process) {
        launcher=Objects.requireNonNull(process);
        // A short-lived initializer may already have exited. Never rediscover its PID as a new process.
        try {if(process.isAlive()) remember(process.toHandle(),ProcessHandle.current().pid());}
        catch(RuntimeException failure) {observationFailure=failure;}
        if(observationFailure==null && process.isAlive() && known.isEmpty()) observationFailure=new IllegalStateException(
            "ProcessBuilder与ProcessHandle进程信息不一致，无法证明归属；请在原生系统环境复测。");
        watcher=Executors.newSingleThreadScheduledExecutor(task->{
            Thread thread=new Thread(task,"campus-owned-process-"+process.pid());thread.setDaemon(true);return thread;
        });
        watcher.scheduleWithFixedDelay(()->{
            synchronized(this) {
                if(closed) return;
                try {observe();} catch(RuntimeException failure) {observationFailure=failure;}
            }
        },0,20,TimeUnit.MILLISECONDS);
    }
    private void remember(ProcessHandle handle,long parent) {
        if(!handle.isAlive()) return;
        var info=handle.info();var started=info.startInstant();
        if(started.isEmpty()) {
            if(handle.isAlive()) throw new IllegalStateException("无法记录本轮子进程身份："+handle.pid());
            return;
        }
        Identity prior=known.get(handle.pid());
        if(prior!=null && !prior.started().equals(started.get()))
            throw new IllegalStateException("本轮进程编号被重用，拒绝按编号操作："+handle.pid());
        known.putIfAbsent(handle.pid(),new Identity(handle,started.get(),parent));
    }
    synchronized void observe() {
        for(Identity ancestor:List.copyOf(known.values())) {
            if(!ancestor.alive()) continue;
            try(var descendants=ancestor.handle().descendants()) {
                for(ProcessHandle child:descendants.toList()) {
                    long parent=child.parent().map(ProcessHandle::pid).orElse(ancestor.handle().pid());
                    remember(child,parent);
                }
            }
        }
    }
    synchronized Map<String,Object> requireService(long pid,Path executable,String optionArgument) throws IOException {
        observe();
        if(observationFailure!=null) throw new IllegalStateException("读取本轮进程树失败。",observationFailure);
        Identity service=known.get(pid);
        if(service==null || !service.alive())
            throw new IllegalStateException("PID文件未指向本轮已跟踪的存活服务进程："+pid);
        var info=service.handle().info();
        Path command=Path.of(info.command().orElseThrow(()->new IllegalStateException("无法核对本轮服务程序路径。"))).toRealPath();
        if(!command.equals(executable.toRealPath())) throw new IllegalStateException("本轮服务程序路径不匹配。");
        // Windows may not expose argv through ProcessHandle.Info. Datadir/PID-file are separately
        // verified over the same JDBC connection before this process may receive SHUTDOWN.
        var arguments=info.arguments();
        if(arguments.isPresent() && !Arrays.stream(arguments.get()).map(OwnedProcessTree::normalizeArgument)
                .anyMatch(value->value.equals(normalizeArgument(optionArgument))))
            throw new IllegalStateException("本轮服务配置文件参数不匹配。");
        var result=new LinkedHashMap<String,Object>();
        result.put("launcherPid",launcher.pid());result.put("servicePid",pid);
        result.put("serviceStartTime",service.started().toString());result.put("observedParentPid",service.observedParent());
        result.put("serviceIsDescendant",pid!=launcher.pid());result.put("programVerified",true);
        result.put("argumentsAvailable",arguments.isPresent());return result;
    }
    private static String normalizeArgument(String value) {
        String normalized=value.replace('\\','/');
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?normalized.toLowerCase(Locale.ROOT):normalized;
    }
    synchronized boolean stopped() {
        observe();
        if(observationFailure!=null) throw new IllegalStateException("无法确认本轮进程树完整退出。",observationFailure);
        return !launcher.isAlive() && known.values().stream().noneMatch(Identity::alive);
    }
    boolean awaitStopped(Duration timeout) throws InterruptedException {
        long deadline=System.nanoTime()+timeout.toNanos();
        do {
            if(stopped()) return true;
            launcher.waitFor(20,TimeUnit.MILLISECONDS);
            Thread.sleep(20);
        } while(System.nanoTime()<deadline);
        return stopped();
    }
    void terminate(Duration timeout) throws InterruptedException {
        synchronized(this) {observe();}
        // Stop the monitor first, so it cannot restart the service during failure cleanup.
        if(launcher.isAlive()) launcher.destroyForcibly();
        long deadline=System.nanoTime()+timeout.toNanos();
        do {
            synchronized(this) {
                observe();
                for(Identity identity:known.values()) if(identity.alive()) identity.handle().destroyForcibly();
            }
            if(stopped()) return;
            Thread.sleep(25);
        } while(System.nanoTime()<deadline);
        if(!stopped()) throw new IllegalStateException("本轮父子进程未能全部退出，临时目录保留。");
    }
    long launcherPid() {return launcher.pid();}
    int launcherExitValue() {return launcher.exitValue();}
    synchronized List<Long> trackedPids() {return List.copyOf(known.keySet());}
    @Override public synchronized void close() {closed=true;watcher.shutdownNow();}
}
