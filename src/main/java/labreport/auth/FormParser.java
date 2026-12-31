package labreport.auth;

import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;

public class FormParser {

    public static Map<String, String> parse(String body) throws Exception {
        Map<String, String> map = new HashMap<>();

        for (String pair : body.split("&")) {
            int separator = pair.indexOf('=');
            if (separator >= 0) {
                map.put(
                        URLDecoder.decode(pair.substring(0, separator), "UTF-8"),
                        URLDecoder.decode(pair.substring(separator + 1), "UTF-8")
                );
            }
        }
        return map;
    }
}
