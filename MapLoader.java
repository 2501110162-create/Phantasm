package filecode;

import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Reads a Tiled .tmj file from the classpath and fills a GameMap. It has its own tiny JSON parser,
 * so it does NOT need the org.json jar. It looks for the file in src/assets/maps/ first.
 *
 * Tiled tips: embed your tilesets ("Embed in map"), use CSV/array tile data (not base64),
 * and add a tile layer called "Collision" for the solid tiles.
 */
public final class MapLoader {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | Array]
    // DIRS stores indexed String data in a fixed-length array.
    private static final String[] DIRS = {"/assets/maps/", "/assets/", "/maps/", "/"};

    private MapLoader() {
    }

    public static void load(GameMap map) {
        String file = map.getTmjName() + ".tmj";
        String path = null, text = null;
        for (String dir : DIRS) {
            text = readText(dir + file);
            if (text != null) { path = dir + file; break; }
        }
        if (text == null)
            throw new IllegalStateException("Map file not found: " + file + "\nPut it in src/assets/maps/" + file);

        Map<String, Object> root = Json.asObject(Json.parse(text));
        int cols = Json.asInt(root.get("width"), 0), rows = Json.asInt(root.get("height"), 0);
        int tw = Math.max(1, Json.asInt(root.get("tilewidth"), GameMap.TILE));
        if (cols <= 0 || rows <= 0) throw new IllegalStateException(file + " has no width/height");
        map.initGrid(cols, rows);
        String dir = path.substring(0, path.lastIndexOf('/') + 1);

        for (Object o : Json.asArray(root.get("tilesets"))) loadTileSet(map, Json.asObject(o), dir, tw);

        for (Object o : Json.asArray(root.get("layers"))) {
            Map<String, Object> l = Json.asObject(o);
            String type = Json.asString(l.get("type"), "");
            String name = Json.asString(l.get("name"), "layer");
            if (type.equals("tilelayer") && l.get("data") instanceof List) {
                List<Object> data = Json.asArray(l.get("data"));

                // [LESSON: DSA | 2D array]
                // g stores indexed int data in nested arrays.
                int[][] g = new int[rows][cols];
                for (int i = 0; i < data.size() && i < rows * cols; i++) g[i / cols][i % cols] = (int) (long) Json.asDouble(data.get(i), 0);
                map.addLayer(name, g, Json.asBool(l.get("visible"), true));
            } else if (type.equals("tilelayer")) {
                System.err.println("[MapLoader] Layer '" + name + "' skipped: use CSV tile data in Tiled (Map > Properties > Tile Layer Format = CSV)");
            } else if (type.equals("objectgroup")) {
                for (Object ob : Json.asArray(l.get("objects"))) {
                    Map<String, Object> obj = Json.asObject(ob);
                    if (Json.asString(obj.get("type"), "").equals("wooden_door")) {
                        // [LESSON: DSA | LinkedHashMap]
                        // Key-value lookup preserving insertion order.
                        Map<String, String> props = new LinkedHashMap<>();
                        for (Object po : Json.asArray(obj.get("properties"))) {
                            Map<String, Object> p = Json.asObject(po);
                            Object v = p.get("value");
                            props.put(Json.asString(p.get("name"), ""),
                                    v instanceof Double ? String.valueOf(((Double) v).intValue()) : String.valueOf(v));
                        }
                        map.addDoor(WoodenDoor.fromTiled(Json.asDouble(obj.get("x"), 0), Json.asDouble(obj.get("y"), 0),
                                Json.asDouble(obj.get("width"), 100), Json.asDouble(obj.get("height"), 50), props));
                        continue;
                    }
                    if (Json.asString(obj.get("name"), "").equalsIgnoreCase("PLAYER_SPAWN"))
                        map.setTiledSpawn(new Point((int) (Json.asDouble(obj.get("x"), 0) / tw), (int) (Json.asDouble(obj.get("y"), 0) / tw)));
                }
            }
        }
    }

    private static void loadTileSet(GameMap map, Map<String, Object> ts, String dir, int defTile) {
        int first = Json.asInt(ts.get("firstgid"), 1);
        String image = Json.asString(ts.get("image"), null);
        int tw = Json.asInt(ts.get("tilewidth"), defTile), th = Json.asInt(ts.get("tileheight"), defTile);
        int columns = Json.asInt(ts.get("columns"), 0), count = Json.asInt(ts.get("tilecount"), 0);
        String base = dir;
        String source = Json.asString(ts.get("source"), null);
        if (source != null) {                          // external .tsx: read the few attributes we need
            String tsxPath = normalize(dir + source);
            String xml = readText(tsxPath);
            if (xml == null) { System.err.println("[MapLoader] Missing tileset " + tsxPath + " (use 'Embed tileset' in Tiled)"); return; }
            base = tsxPath.substring(0, tsxPath.lastIndexOf('/') + 1);
            tw = attr(xml, "tilewidth", tw);
            th = attr(xml, "tileheight", th);
            columns = attr(xml, "columns", 0);
            count = attr(xml, "tilecount", 0);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("<image[^>]*source=\"([^\"]+)\"").matcher(xml);
            if (m.find()) image = m.group(1);
        }
        BufferedImage img = image == null ? null : findImage(base, image);
        if (img == null) { System.err.println("[MapLoader] Tileset image not found: " + image + " (put the PNG next to the .tmj)"); return; }
        if (columns <= 0) columns = img.getWidth() / tw;
        if (count <= 0) count = columns * (img.getHeight() / th);
        map.addTileSet(new GameMap.TileSet(first, img, tw, th, columns, count));
    }

    /** Tries the path relative to the .tmj first, then the same file name in the usual asset folders. */
    private static BufferedImage findImage(String base, String image) {
        BufferedImage img = readImage(normalize(base + image));
        if (img != null) return img;
        String name = image.substring(image.lastIndexOf('/') + 1);
        for (String dir : DIRS) {
            img = readImage(dir + name);
            if (img != null) return img;
        }
        return null;
    }

    private static int attr(String xml, String name, int def) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b" + name + "=\"(\\d+)\"").matcher(xml);
        return m.find() ? Integer.parseInt(m.group(1)) : def;
    }

    private static String normalize(String path) {
        // [LESSON: DSA | Stack (ArrayDeque)]
        // Stores path segments; removes the most recent segment for .. (LIFO).
        ArrayDeque<String> st = new ArrayDeque<>();
        for (String p : path.split("/")) {
            if (p.isEmpty() || p.equals(".")) continue;
            if (p.equals("..")) { if (!st.isEmpty()) st.removeLast(); } else st.addLast(p);
        }
        return "/" + String.join("/", st);
    }

    private static String readText(String path) {
        try (InputStream in = MapLoader.class.getResourceAsStream(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) { return null; }
    }

    private static BufferedImage readImage(String path) {
        try (InputStream in = MapLoader.class.getResourceAsStream(path)) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException e) { return null; }
    }

    // =====================================================================================
    /** Tiny dependency-free JSON parser (objects -> Map, arrays -> List, numbers -> Double). */
    private static final class Json {
        private final String s;
        private int i;

        private Json(String s) {
            this.s = s;
        }

        static Object parse(String text) {
            return new Json(text).value();
        }

        @SuppressWarnings("unchecked")
        static Map<String, Object> asObject(Object o) {
            return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>();
        }
        @SuppressWarnings("unchecked")

        // [LESSON: DSA | ArrayList]
        // Resizable, ordered list.
        static List<Object> asArray(Object o) {
            return o instanceof List ? (List<Object>) o : new ArrayList<>();
        }
        static int asInt(Object o, int def) {
            return o instanceof Number ? ((Number) o).intValue() : def;
        }
        static double asDouble(Object o, double def) {
            return o instanceof Number ? ((Number) o).doubleValue() : def;
        }
        static String asString(Object o, String def) {
            return o instanceof String ? (String) o : def;
        }
        static boolean asBool(Object o, boolean def) {
            return o instanceof Boolean ? (Boolean) o : def;
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private Object value() {
            ws();
            switch (s.charAt(i)) {
                case '{': return object();
                case '[': return array();
                case '"': return string();
                case 't': i += 4; return Boolean.TRUE;
                case 'f': i += 5; return Boolean.FALSE;
                case 'n': i += 4; return null;
                default:  return number();
            }
        }

        private Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++;
            ws();
            if (s.charAt(i) == '}') { i++; return m; }
            while (true) {
                ws();
                String k = string();
                ws();
                i++;                         // ':'
                m.put(k, value());
                ws();
                if (s.charAt(i++) == '}') return m;
            }
        }

        private List<Object> array() {
            List<Object> a = new ArrayList<>();
            i++;
            ws();
            if (s.charAt(i) == ']') { i++; return a; }
            while (true) {
                a.add(value());
                ws();
                if (s.charAt(i++) == ']') return a;
            }
        }

        private String string() {
            StringBuilder sb = new StringBuilder();
            i++;                                   // opening quote
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    char n = s.charAt(i++);
                    switch (n) {
                        case 'n': sb.append('\n'); break;
                        case 't': sb.append('\t'); break;
                        case 'r': sb.append('\r'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                        default:  sb.append(n);
                    }
                } else {
                    sb.append(c);
                }
            }
        }

        private Double number() {
            int st = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            return Double.valueOf(s.substring(st, i));
        }
    }
}
