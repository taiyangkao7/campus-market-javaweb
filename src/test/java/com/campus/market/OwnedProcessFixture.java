package com.campus.market;

import java.nio.file.*;
import java.util.*;

/** Small real subprocess used only by process-lifecycle regression checks. */
public final class OwnedProcessFixture {
    public static void main(String[] args) throws Exception {
        if(args[0].equals("forward")) {
            Process service=new ProcessBuilder(Arrays.copyOfRange(args,1,args.length)).inheritIO().start();
            System.exit(service.waitFor());return;
        }
        Path root=Path.of(args[1]);
        if(args[0].equals("leaf")) {
            Files.writeString(root.resolve("leaf.pid"),Long.toString(ProcessHandle.current().pid()));
            while(!Files.exists(root.resolve("leaf.stop"))) Thread.sleep(25);
            return;
        }
        Process child=new ProcessBuilder(javaExecutable(),"-cp",System.getProperty("java.class.path"),
            OwnedProcessFixture.class.getName(),"leaf",root.toString(),"--fixture-token=owned").inheritIO().start();
        Files.writeString(root.resolve("launcher.ready"),Long.toString(child.pid()));
        if(args[0].equals("detach")) {
            while(!Files.exists(root.resolve("detach.now"))) Thread.sleep(25);
            return;
        }
        System.exit(child.waitFor());
    }
    static String javaExecutable() {
        return Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?"java.exe":"java").toString();
    }
}
