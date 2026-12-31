package com.campus.market;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.Comparator;
import java.util.function.BooleanSupplier;

/** Bounded retry for delayed Windows file-handle release, scoped to one owned directory. */
final class OwnedRuntimeDirectory {
    @FunctionalInterface interface Delete {void remove(Path path) throws IOException;}
    static void remove(Path root,BooleanSupplier allStopped,Duration timeout) throws IOException,InterruptedException {
        remove(root,allStopped,timeout,Files::deleteIfExists);
    }
    static void remove(Path root,BooleanSupplier allStopped,Duration timeout,Delete deletion) throws IOException,InterruptedException {
        long deadline=System.nanoTime()+timeout.toNanos();IOException last=null;
        do {
            if(!allStopped.getAsBoolean()) throw new IllegalStateException("本轮进程或监听端口仍存活，未删除临时数据。");
            if(Files.isSymbolicLink(root)) throw new IOException("临时根目录已被替换为链接，拒绝清理。");
            if(Files.notExists(root,LinkOption.NOFOLLOW_LINKS)) return;
            try {
                java.util.List<Path> paths;
                try(var files=Files.walk(root)) {paths=files.sorted(Comparator.reverseOrder()).toList();}
                for(Path path:paths) deletion.remove(path);
                if(Files.notExists(root,LinkOption.NOFOLLOW_LINKS)) return;
            } catch(IOException failure) {last=failure;}
            long remaining=deadline-System.nanoTime();
            if(remaining>0) Thread.sleep(Math.max(1,Math.min(100,Duration.ofNanos(remaining).toMillis())));
        } while(System.nanoTime()<deadline);
        throw new IOException("本轮进程已退出，但临时文件在等待后仍无法删除；原始失败和目录保留供排查。",last);
    }
}
