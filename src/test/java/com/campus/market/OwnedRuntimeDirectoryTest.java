package com.campus.market;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

class OwnedRuntimeDirectoryTest {
    @TempDir Path parent;
    private Path fixture() throws Exception {
        Path root=Files.createDirectory(parent.resolve("owned runtime"));Files.writeString(root.resolve("undo_002"),"evidence");return root;
    }
    @Test void runningProcessPreventsAnyDeletion() throws Exception {
        Path root=fixture();var deleted=new AtomicInteger();
        assertThatThrownBy(()->OwnedRuntimeDirectory.remove(root,()->false,Duration.ofMillis(10),path->deleted.incrementAndGet()))
            .isInstanceOf(IllegalStateException.class);
        assertThat(deleted.get()).isZero();assertThat(root.resolve("undo_002")).exists();
    }
    @Test void temporaryWindowsSharingViolationIsRetriedAfterExit() throws Exception {
        Path root=fixture();var attempts=new AtomicInteger();
        OwnedRuntimeDirectory.remove(root,()->true,Duration.ofSeconds(2),path->{
            if(attempts.incrementAndGet()<=2) throw new AccessDeniedException(path.toString(),null,"file still in use");
            Files.deleteIfExists(path);
        });
        assertThat(root).doesNotExist();assertThat(attempts.get()).isGreaterThan(2);
    }
    @Test void permanentLockPreservesOriginalIoErrorAndOwnedDirectory() throws Exception {
        Path root=fixture();
        assertThatThrownBy(()->OwnedRuntimeDirectory.remove(root,()->true,Duration.ofMillis(30),path->{throw new AccessDeniedException(path.toString());}))
            .isInstanceOf(IOException.class).hasCauseInstanceOf(AccessDeniedException.class);
        assertThat(root.resolve("undo_002")).exists();
    }
    @Test void cleanupIsConfinedToOwnedTreeAndIsIdempotent() throws Exception {
        Path root=fixture(),other=parent.resolve("another-instance");Files.createDirectory(other);Files.writeString(other.resolve("keep"),"x");
        OwnedRuntimeDirectory.remove(root,()->true,Duration.ofSeconds(1));
        OwnedRuntimeDirectory.remove(root,()->true,Duration.ofSeconds(1));
        assertThat(root).doesNotExist();assertThat(other.resolve("keep")).hasContent("x");
    }
    @Test void changedLivenessDuringRetryStopsCleanup() throws Exception {
        Path root=fixture();var checks=new AtomicInteger();
        assertThatThrownBy(()->OwnedRuntimeDirectory.remove(root,()->checks.incrementAndGet()==1,Duration.ofSeconds(1),path->{
            throw new AccessDeniedException(path.toString());
        })).isInstanceOf(IllegalStateException.class);
        assertThat(root.resolve("undo_002")).exists();
    }
    @Test void nestedFilesAreDeletedAfterTheCallerConfirmsExit() throws Exception {
        Path root=fixture(),data=Files.createDirectory(root.resolve("data"));Files.writeString(data.resolve("ibdata1"),"x");
        OwnedRuntimeDirectory.remove(root,()->true,Duration.ofSeconds(1));assertThat(root).doesNotExist();
    }
}
