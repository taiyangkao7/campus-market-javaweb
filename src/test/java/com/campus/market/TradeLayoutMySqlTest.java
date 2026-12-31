package com.campus.market;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.assertj.core.api.Assertions.*;

/** Real browser geometry and interaction checks interleaved with the existing HTTP transaction workflow. */
@EnabledIfSystemProperty(named="b.layout.mysql",matches="true")
class TradeLayoutMySqlTest extends TradeHttpAcceptance {
    @Override String reviewBody() {return NEGATIVE+"A".repeat(220);}
    @Override Path reportDirectory() {return Path.of("target","trade-layout");}
    @Override void stage(String name,Checked check) throws Exception {
        super.stage(name,check);
        if(name.startsWith("04-")) {
            var form=new HashMap<>(productForm("HTTP交接验收教材_"+"LayoutTitle".repeat(9),15));
            postJson(login("seller"),"/api/products/"+product+"/update",form,200);
        }
        String phase=name.startsWith("08-")?"waiting":name.startsWith("14-")?"completed":name.startsWith("15-")?"reviewed":name.startsWith("17-")?"hidden":name.startsWith("19-")?"closed":null;
        if(phase==null)return;
        Files.createDirectories(reportDirectory());
        String node=System.getenv("B_UI_NODE");assertThat(node).as("B_UI_NODE is required").isNotBlank();
        var payload=new LinkedHashMap<String,Object>();payload.put("baseUrl","http://127.0.0.1:"+port+"/");
        payload.put("password",loginPassword);payload.put("order",order);payload.put("product",product);payload.put("review",review);
        payload.put("closedProduct",blockedProduct);payload.put("reviewText",reviewBody());payload.put("phase",phase);
        payload.put("futureTime",LocalDateTime.now(ZoneOffset.ofHours(8)).plusDays(5).withNano(0).toString());
        payload.put("outputDirectory",reportDirectory().toAbsolutePath().toString());
        var process=new ProcessBuilder(node,Path.of("scripts","verify-trade-layout.mjs").toAbsolutePath().toString())
            .redirectErrorStream(true).redirectOutput(reportDirectory().resolve(phase+"-browser.log").toFile()).start();
        try(var input=process.getOutputStream()) {input.write(json.writeValueAsBytes(payload));}
        if(!process.waitFor(60,TimeUnit.SECONDS)) {process.destroyForcibly();process.waitFor(10,TimeUnit.SECONDS);throw new IllegalStateException("Browser phase timed out: "+phase);}
        assertThat(process.exitValue()).as("browser phase %s; inspect target/trade-layout/%s.json",phase,phase).isZero();
    }
}
