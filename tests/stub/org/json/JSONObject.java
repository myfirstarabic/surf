package org.json;
import java.util.HashMap;
import java.util.Map;
/** Minimal stand-in so Android-free classes can run on a desktop JVM. */
public class JSONObject {
    private final Map<String, Object> map = new HashMap<String, Object>();
    public JSONObject put(String k, Object v) { map.put(k, v); return this; }
    public String optString(String k) { Object v = map.get(k); return v == null ? "" : String.valueOf(v); }
    public String optString(String k, String d) { Object v = map.get(k); return v == null ? d : String.valueOf(v); }
    public long optLong(String k) { Object v = map.get(k); return v instanceof Number ? ((Number) v).longValue() : 0L; }
    public long optLong(String k, long d) { Object v = map.get(k); return v instanceof Number ? ((Number) v).longValue() : d; }
    public int optInt(String k) { return (int) optLong(k); }
    public int optInt(String k, int d) { return (int) optLong(k, d); }
}
