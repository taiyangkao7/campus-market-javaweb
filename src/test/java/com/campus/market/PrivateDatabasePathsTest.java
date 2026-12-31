package com.campus.market;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

class PrivateDatabasePathsTest {
    @Test void windowsPathsUseQuotedForwardSlashesIncludingProgramFiles() {
        assertThat(PrivateMySqlPaths.optionPath("C:\\Program Files\\MySQL\\MySQL Server 8.0"))
            .isEqualTo("\"C:/Program Files/MySQL/MySQL Server 8.0\"");
        assertThat(PrivateMySqlPaths.optionPath("D:\\acceptance sample\\data"))
            .isEqualTo("\"D:/acceptance sample/data\"");
    }
    @Test void asciiPrefixAloneCannotHideANonAsciiParent() {
        assertThatThrownBy(()->PrivateMySqlPaths.requireAscii("C:/Users/中文/AppData/Local/Temp/campus-mysql-123"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("-TempRoot");
    }
    @Test void configurationPathsRejectNewlinesAndQuotes() {
        assertThatThrownBy(()->PrivateMySqlPaths.optionPath("C:/temp\n[mysqld]" )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->PrivateMySqlPaths.optionPath("C:/temp/\"quoted\"" )).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void eachRunGetsANewAsciiDirectoryOutsideTheBuildFolder(@TempDir Path parent) throws Exception {
        // This unit test exercises directory ownership on hosts with an ASCII temp parent.
        if(!PrivateMySqlPaths.ascii(parent.toRealPath().toString())) {
            assertThatThrownBy(()->PrivateMySqlPaths.createWorkDirectory(parent)).isInstanceOf(IllegalArgumentException.class);return;
        }
        Path one=PrivateMySqlPaths.createWorkDirectory(parent),two=PrivateMySqlPaths.createWorkDirectory(parent);
        try {
            assertThat(one).isNotEqualTo(two);assertThat(one.getParent()).isEqualTo(parent.toRealPath());
            assertThat(PrivateMySqlPaths.ascii(one.toString())).isTrue();assertThat(one.getFileName().toString()).startsWith("campus-mysql-");
        } finally {Files.delete(one);Files.delete(two);}
    }
    @Test void generatedDirectoryOptionsAreScopedToTheProvidedPaths(@TempDir Path parent) {
        if(!PrivateMySqlPaths.ascii(parent.toString())) {
            assertThatThrownBy(()->PrivateMySqlPaths.directoryOptions(parent.resolve("bin"),parent.resolve("data")))
                .isInstanceOf(IllegalArgumentException.class);return;
        }
        String options=PrivateMySqlPaths.directoryOptions(parent.resolve("MySQL Server 8.0/bin"),parent.resolve("sample data"));
        assertThat(options).startsWith("[mysqld]\n").contains("basedir=\"","datadir=\"").doesNotContain("password");
        assertThat(options.lines().count()).isEqualTo(3);
    }
}
