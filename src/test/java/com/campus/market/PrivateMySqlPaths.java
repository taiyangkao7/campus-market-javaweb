package com.campus.market;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** MySQL's Windows path handling depends on the ANSI code page; private runtime paths stay ASCII. */
final class PrivateMySqlPaths {
    static boolean ascii(String value) {return value!=null && value.chars().allMatch(c->c>=32 && c<127);}
    static void requireAscii(String value) {
        if(!ascii(value)) throw new IllegalArgumentException("独立MySQL需要ASCII临时根目录，请用-TempRoot指定，例如D:/campus-market-test-temp。");
    }
    static Path createWorkDirectory(Path root) throws IOException {
        Path parent=root.toRealPath();requireAscii(parent.toString());
        if(!Files.isDirectory(parent)) throw new IllegalArgumentException("独立MySQL临时根目录不是文件夹。");
        return Files.createTempDirectory(parent,"campus-mysql-").toRealPath();
    }
    static String optionPath(String value) {
        requireAscii(value);
        if(value.indexOf('"')>=0) throw new IllegalArgumentException("MySQL路径不能包含引号。");
        return "\""+value.replace('\\','/')+"\"";
    }
    static String directoryOptions(Path bin,Path data) {
        return "[mysqld]\n"+"basedir="+optionPath(bin.getParent().toString())+"\n"
            +"datadir="+optionPath(data.toString())+"\n";
    }
}
