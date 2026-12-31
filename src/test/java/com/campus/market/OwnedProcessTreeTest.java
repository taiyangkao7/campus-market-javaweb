package com.campus.market;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Deterministic native-API snapshots; actual OS execution uses NativeOwnedProcessProbe and the MySQL script. */
class OwnedProcessTreeTest {
    static final Path PROGRAM=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?"java.exe":"java");
    static final String OPTION="--defaults-file=owned/server.ini";
    private static final class Node {
        final ProcessHandle handle=mock(ProcessHandle.class);
        final Process process=mock(Process.class);
        final List<Node> descendants=new ArrayList<>();
        volatile boolean alive=true,killed;
        volatile Instant start=Instant.parse("2026-01-01T00:00:00Z");
        volatile String command=PROGRAM.toString();
        volatile Optional<String[]> arguments=Optional.of(new String[]{OPTION});
        Node(long pid,Node parent) {
            when(handle.pid()).thenReturn(pid);when(handle.isAlive()).thenAnswer(call->alive);
            when(handle.parent()).thenAnswer(call->parent==null?Optional.empty():Optional.of(parent.handle));
            when(handle.descendants()).thenAnswer(call->descendants.stream().filter(node->node.alive).map(node->node.handle));
            when(handle.info()).thenAnswer(call->{
                var info=mock(ProcessHandle.Info.class);
                when(info.startInstant()).thenReturn(alive?Optional.ofNullable(start):Optional.empty());
                when(info.command()).thenReturn(Optional.of(command));when(info.arguments()).thenReturn(arguments);return info;
            });
            when(handle.destroyForcibly()).thenAnswer(call->{killed=true;alive=false;return true;});
            when(process.pid()).thenReturn(pid);when(process.toHandle()).thenReturn(handle);
            when(process.isAlive()).thenAnswer(call->alive);
            when(process.exitValue()).thenAnswer(call->{if(alive) throw new IllegalThreadStateException();return 0;});
            try {when(process.waitFor(anyLong(),any(TimeUnit.class))).thenAnswer(call->!alive);}catch(InterruptedException impossible) {throw new AssertionError(impossible);}
            when(process.destroyForcibly()).thenAnswer(call->{killed=true;alive=false;return process;});
            if(parent!=null) parent.descendants.add(this);
        }
    }
    private void cleanup(OwnedProcessTree tree) throws Exception {try {tree.terminate(Duration.ofSeconds(1));}finally {tree.close();}}
    @Test void launcherCanAlsoBeTheService() throws Exception {
        var root=new Node(100,null);var tree=new OwnedProcessTree(root.process);
        try {assertThat(tree.requireService(100,PROGRAM,OPTION).get("serviceIsDescendant")).isEqualTo(false);}finally {cleanup(tree);}
    }
    @Test void actualChildServiceMayDifferFromLauncher() throws Exception {
        var root=new Node(100,null);var child=new Node(101,root);var tree=new OwnedProcessTree(root.process);
        try {
            var result=tree.requireService(101,PROGRAM,OPTION);
            assertThat(result.get("launcherPid")).isEqualTo(100L);assertThat(result.get("servicePid")).isEqualTo(101L);
            assertThat(result.get("serviceIsDescendant")).isEqualTo(true);assertThat(result.get("observedParentPid")).isEqualTo(100L);
        }finally {cleanup(tree);}
    }
    @Test void unrelatedSameProgramIsRejectedAndNeverTerminated() throws Exception {
        var root=new Node(100,null);var foreign=new Node(200,null);var tree=new OwnedProcessTree(root.process);
        try {
            assertThatThrownBy(()->tree.requireService(200,PROGRAM,OPTION)).isInstanceOf(IllegalStateException.class);
            cleanup(tree);assertThat(foreign.alive).isTrue();assertThat(foreign.killed).isFalse();
        }finally {tree.close();}
    }
    @Test void wrongExecutableIsRejected() throws Exception {
        var root=new Node(100,null);root.command=Path.of(System.getProperty("java.home")).toString();var tree=new OwnedProcessTree(root.process);
        try {assertThatThrownBy(()->tree.requireService(100,PROGRAM,OPTION)).isInstanceOf(IllegalStateException.class).hasMessageContaining("程序路径不匹配");}
        finally {cleanup(tree);}
    }
    @Test void availableArgumentsMustMatchOwnedConfiguration() throws Exception {
        var root=new Node(100,null);root.arguments=Optional.of(new String[]{"--defaults-file=another/server.ini"});var tree=new OwnedProcessTree(root.process);
        try {assertThatThrownBy(()->tree.requireService(100,PROGRAM,OPTION)).isInstanceOf(IllegalStateException.class).hasMessageContaining("配置文件参数不匹配");}
        finally {cleanup(tree);}
    }
    @Test void unavailableWindowsArgumentsRemainExplicitlyRecorded() throws Exception {
        var root=new Node(100,null);root.arguments=Optional.empty();var tree=new OwnedProcessTree(root.process);
        try {assertThat(tree.requireService(100,PROGRAM,OPTION).get("argumentsAvailable")).isEqualTo(false);}
        finally {cleanup(tree);}
    }
    @Test void observedChildRemainsTrackedAfterParentExit() throws Exception {
        var root=new Node(100,null);var child=new Node(101,root);var tree=new OwnedProcessTree(root.process);
        try {
            tree.observe();root.alive=false;
            assertThat(tree.awaitStopped(Duration.ofMillis(25))).isFalse();
            assertThat(tree.requireService(101,PROGRAM,OPTION).get("servicePid")).isEqualTo(101L);
            cleanup(tree);assertThat(child.killed).isTrue();
        }finally {tree.close();}
    }
    @Test void pidReuseDoesNotAuthorizeOrKillANewIdentity() throws Exception {
        var root=new Node(100,null);var tree=new OwnedProcessTree(root.process);
        try {
            root.start=root.start.plusSeconds(1);
            assertThatThrownBy(()->tree.requireService(100,PROGRAM,OPTION)).isInstanceOf(IllegalStateException.class);
            tree.observe();assertThat(tree.trackedPids()).containsExactly(100L);
            root.alive=false;cleanup(tree);verify(root.handle,never()).destroyForcibly();
        }finally {tree.close();}
    }
    @Test void stoppedRequiresEveryObservedProcessToExit() throws Exception {
        var root=new Node(100,null);var child=new Node(101,root);var tree=new OwnedProcessTree(root.process);
        try {tree.observe();root.alive=false;assertThat(tree.stopped()).isFalse();child.alive=false;assertThat(tree.stopped()).isTrue();}
        finally {cleanup(tree);}
    }
    @Test void cleanupRevisitsTrackedDescendantsAndIsIdempotent() throws Exception {
        var root=new Node(100,null);var child=new Node(101,root);var tree=new OwnedProcessTree(root.process);
        try {
            tree.observe();cleanup(tree);assertThat(root.killed).isTrue();assertThat(child.killed).isTrue();
            tree.terminate(Duration.ofMillis(10));assertThat(tree.stopped()).isTrue();
        }finally {tree.close();}
    }
    @Test void inconsistentNativeProcessInformationFailsClosed() throws Exception {
        var root=new Node(100,null);when(root.handle.isAlive()).thenReturn(false);
        var tree=new OwnedProcessTree(root.process);
        try {
            assertThatThrownBy(()->tree.requireService(100,PROGRAM,OPTION)).isInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("ProcessBuilder与ProcessHandle进程信息不一致，无法证明归属；请在原生系统环境复测。");
            assertThatThrownBy(()->tree.terminate(Duration.ofMillis(10))).isInstanceOf(IllegalStateException.class);
            assertThat(root.killed).isTrue();
        }finally {tree.close();}
    }
    @Test void missingInitialIdentityStillRetainsTheExactLauncherForCleanup() throws Exception {
        var root=new Node(100,null);root.start=null;
        var tree=new OwnedProcessTree(root.process);
        try {
            assertThatThrownBy(()->tree.requireService(100,PROGRAM,OPTION)).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(()->tree.terminate(Duration.ofMillis(10))).isInstanceOf(IllegalStateException.class);
            assertThat(root.killed).isTrue();verify(root.handle,never()).destroyForcibly();
        }finally {tree.close();}
    }
}
