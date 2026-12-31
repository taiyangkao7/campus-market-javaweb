package com.campus.market;

import java.nio.file.*;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

class DatabaseRestartEvidenceTest {
    @TempDir Path root;
    final ObjectMapper json=new ObjectMapper();
    final Map<String,Object> clean=Map.of("allTrackedProcessesStopped",true,"listenerClosed",true,"runtimeDirectoryRemoved",true);
    @Test void startupFailureCannotReuseAPassFromAnotherRun() throws Exception {
        Path report=root.resolve("result.json");
        DatabaseRestartEvidence.write(report,json,clean,true,true,true,null);
        var result=json.readTree(report.toFile());assertThat(result.path("result").asText()).isEqualTo("FAIL");
        assertThat(result.path("stages").size()).isZero();assertThat(result.path("failurePhase").asText()).contains("before-workflow");
    }
    @Test void cleanupFailureChangesWorkflowPassToFailAndPreservesStageEvidence() throws Exception {
        Path report=root.resolve("result.json");Files.writeString(report,"{\"result\":\"PASS\",\"stages\":[{\"stage\":\"20\",\"result\":\"PASS\"}]}");
        DatabaseRestartEvidence.write(report,json,Map.of("allTrackedProcessesStopped",true,"listenerClosed",true),true,false,true,new java.io.IOException("undo_002 still locked"));
        var result=json.readTree(report.toFile());assertThat(result.path("result").asText()).isEqualTo("FAIL");
        assertThat(result.path("stages").size()).isEqualTo(1);assertThat(result.path("shutdownFailure").asText()).contains("undo_002");
    }
    @Test void successfulCleanupDoesNotEraseEarlierWorkflowFailure() throws Exception {
        Path report=root.resolve("result.json");Files.writeString(report,"{\"result\":\"FAIL\",\"stages\":[]}");
        DatabaseRestartEvidence.write(report,json,clean,true,true,true,null);
        assertThat(json.readTree(report.toFile()).path("result").asText()).isEqualTo("FAIL");
    }
    @Test void verifiedSuccessfulCleanupKeepsPassAndWritesSeparateProcessEvidence() throws Exception {
        Path report=root.resolve("result.json");Files.writeString(report,"{\"result\":\"PASS\",\"stages\":[]}");
        DatabaseRestartEvidence.write(report,json,clean,true,true,true,null);
        var result=json.readTree(report.toFile());assertThat(result.path("result").asText()).isEqualTo("PASS");
        assertThat(result.path("databaseStopped").asBoolean()).isTrue();assertThat(root.resolve("process-evidence.json")).exists();
        assertThat(root.resolve("result.json.tmp")).doesNotExist();
    }
}
