package labreport.server;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import org.junit.Test;

import labreport.auth.FormParser;

public class PanelHandlerKeywordsTest {

    @Test
    public void indexedFormFieldsPreserveLineBreaksWithinAResultSuggestion() throws Exception {
        Map<String, String> params = FormParser.parse(
                "keyword_0=Culture+result%3A%0ANo+growth+after+48+hours");

        assertEquals(Collections.singletonList("Culture result:\nNo growth after 48 hours"),
                PanelHandler.parseComponentKeywords(params, null));
    }

    @Test
    public void legacyKeywordPayloadStillTreatsEachLineAsASeparateSuggestion() {
        assertEquals(Arrays.asList("Positive", "Negative"),
                PanelHandler.parseComponentKeywords(Collections.<String, String>emptyMap(),
                        "Positive\nNegative"));
    }
}
