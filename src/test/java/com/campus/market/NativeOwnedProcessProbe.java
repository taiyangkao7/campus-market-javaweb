package com.campus.market;

import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Optional native probe: java -cp target/test-classes com.campus.market.NativeOwnedProcessProbe REPORT_DIRECTORY */
public final class NativeOwnedProcessProbe {
    private static Process launch(String mode,Path root) throws Exception {
        Files.createDirectories(root);
        return new ProcessBuilder(OwnedProcessFixture.javaExecutable(),"-cp",System.getProperty("java.class.path"),
            OwnedProcessFixture.class.getName(),mode,root.toString(),"--fixture-token=owned")
            .redirectErrorStream(true).redirectOutput(root.resolve("process.log").toFile()).start();
    }
    private static long pid(Path root) throws Exception {
        long deadline=System.nanoTime()+Duration.ofSeconds(8).toNanos();Path file=root.resolve("leaf.pid");
        do {if(Files.exists(file)) try {return Long.parseLong(Files.readString(file));}catch(NumberFormatException ignored) {}Thread.sleep(25);}while(System.nanoTime()<deadline);
        throw new IllegalStateException("Native child not ready");
    }
    public static void main(String[] args) throws Exception {
        Path output=Path.of(args[0]).toAbsolutePath();Files.createDirectories(output);
        var notes=new ArrayList<String>();notes.add("OS="+System.getProperty("os.name"));notes.add("Java="+System.getProperty("java.version"));
        Path root=Files.createTempDirectory("campus-native-process-");var trees=new ArrayList<OwnedProcessTree>();
        Throwable primary=null;
        try {
            Process parent=launch("detach",root.resolve("owned"));var tree=new OwnedProcessTree(parent);trees.add(tree);
            long service=pid(root.resolve("owned"));var evidence=tree.requireService(service,Path.of(OwnedProcessFixture.javaExecutable()),"--fixture-token=owned");
            if(parent.pid()==service) throw new AssertionError("Expected distinct native parent/child");notes.add("service="+evidence);
            Process foreign=launch("leaf",root.resolve("foreign"));var foreignTree=new OwnedProcessTree(foreign);trees.add(foreignTree);long other=pid(root.resolve("foreign"));
            try {tree.requireService(other,Path.of(OwnedProcessFixture.javaExecutable()),"--fixture-token=owned");throw new AssertionError("Foreign PID accepted");}
            catch(IllegalStateException expected) {notes.add("unrelatedPidRejected=true");}
            Files.writeString(root.resolve("owned/detach.now"),"exit");
            if(!parent.waitFor(5,TimeUnit.SECONDS) || tree.stopped()) throw new AssertionError("Lost child service identity");
            tree.requireService(service,Path.of(OwnedProcessFixture.javaExecutable()),"--fixture-token=owned");notes.add("childRetainedAfterParentExit=true");
            Files.writeString(root.resolve("owned/leaf.stop"),"exit");
            if(!tree.awaitStopped(Duration.ofSeconds(8))) throw new AssertionError("Service failed to exit");
            if(!foreign.isAlive()) throw new AssertionError("Foreign process was affected");notes.add("foreignProcessSurvived=true");
            Files.writeString(root.resolve("foreign/leaf.stop"),"exit");
            if(!foreignTree.awaitStopped(Duration.ofSeconds(8))) throw new AssertionError("Foreign fixture failed to exit");
            OwnedRuntimeDirectory.remove(root,()->trees.stream().allMatch(OwnedProcessTree::stopped),Duration.ofSeconds(5));
            notes.add("ownedDirectoryRemoved=true");notes.add("result=PASS");
        } catch(Exception|AssertionError failure) {primary=failure;notes.add("result=FAIL");notes.add("failure="+failure);throw failure;}
        finally {
            Exception cleanupFailure=null;
            for(var tree:trees) try {tree.terminate(Duration.ofSeconds(5));}
            catch(Exception failure) {
                notes.add("cleanupFailure="+failure);
                if(cleanupFailure==null) cleanupFailure=failure;else cleanupFailure.addSuppressed(failure);
            } finally {tree.close();}
            if(cleanupFailure!=null) {notes.remove("result=PASS");if(!notes.contains("result=FAIL")) notes.add("result=FAIL");}
            try {Files.write(output.resolve("native-process-probe.txt"),notes);}
            catch(Exception failure) {if(cleanupFailure==null) cleanupFailure=failure;else cleanupFailure.addSuppressed(failure);}
            if(cleanupFailure!=null) {if(primary!=null) primary.addSuppressed(cleanupFailure);else throw cleanupFailure;}
        }
    }
}
