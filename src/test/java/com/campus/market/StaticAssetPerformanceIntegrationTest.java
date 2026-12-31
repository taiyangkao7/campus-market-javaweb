package com.campus.market;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class StaticAssetPerformanceIntegrationTest {
    @Autowired MockMvc mvc;

    @Test
    void versionedStylesAndImagesCanBeCachedWithoutCachingPages() throws Exception {
        var page=mvc.perform(get("/login")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control",containsString("no-store"))).andReturn();
        var css=Pattern.compile("/css/app-[0-9a-f]{32}\\.css").matcher(page.getResponse().getContentAsString());
        assertThat(css.find()).isTrue();
        var style=mvc.perform(get(css.group())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control",allOf(containsString("private"),containsString("max-age=86400"),not(containsString("no-store")))))
                .andReturn();
        var image=Pattern.compile("(?:\\.\\./images/|/images/)(campus-hero-[0-9a-f]{32}\\.webp)").matcher(style.getResponse().getContentAsString());
        assertThat(image.find()).isTrue();
        mvc.perform(get("/images/"+image.group(1))).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/webp"));
    }

    @Test
    void privateApiAndAuthorizationResponsesAreNeverCached() throws Exception {
        mvc.perform(get("/api/session")).andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control",containsString("no-store")));
        mvc.perform(get("/internal/team-download-access")).andExpect(status().isFound())
                .andExpect(header().string("Cache-Control",containsString("no-store")));
    }
}
