package com.campus.market;

import java.io.IOException;
import java.nio.file.*;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Cleanup cannot turn a failed/absent workflow into PASS or leave a stale PASS behind. */
final class DatabaseRestartEvidence {
    static void write(Path report,ObjectMapper json,Map<String,Object> lifecycle,boolean stopped,boolean removed,
                      boolean ascii,Throwable failure) throws IOException {
        Files.createDirectories(report.getParent());
        ObjectNode result;
        if(Files.exists(report)) result=(ObjectNode)json.readTree(report.toFile());
        else {
            result=json.createObjectNode();result.put("result","FAIL");result.putArray("stages");
            result.put("fixtureCleanup",false);result.put("failurePhase","database-startup-before-workflow");
        }
        if(failure!=null || !stopped || !removed || !Boolean.TRUE.equals(lifecycle.get("allTrackedProcessesStopped"))
            || !Boolean.TRUE.equals(lifecycle.get("listenerClosed"))) result.put("result","FAIL");
        result.put("databaseStopped",stopped);result.put("dataDirectoryRemoved",removed);result.put("asciiRuntimePaths",ascii);
        result.setAll((ObjectNode)json.valueToTree(lifecycle));
        if(failure!=null) result.put("shutdownFailure",failure.getClass().getSimpleName()+": "+failure.getMessage());
        json.writerWithDefaultPrettyPrinter().writeValue(report.resolveSibling("process-evidence.json").toFile(),lifecycle);
        Path temporary=report.resolveSibling(report.getFileName()+".tmp");
        json.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(),result);
        Files.move(temporary,report,StandardCopyOption.REPLACE_EXISTING);
    }
}
