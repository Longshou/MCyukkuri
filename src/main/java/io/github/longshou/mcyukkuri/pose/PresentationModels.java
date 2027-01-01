package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The single reader of the presentation revision files ({@code yukkuri_presentation/*.json}) on the server and for
 * the offline pose tools. A request streams one file to the model or field it needs, so the whole file's JSON tree is
 * never built or kept. Callers extract compact data or one model's revision from the stream.
 */
public final class PresentationModels {
    /** Revision layers applied to a model, in apply order. */
    public static final List<String> FILES = List.of("placement_fit", "motion_corrections", "house_ecology", "toilet_contact", "face_library");
    private static final Map<String, Integer> FORMATS = Map.of(
            "placement_fit", 1, "motion_corrections", 2, "house_ecology", 1, "toilet_contact", 1, "face_library", 1);
    private static final String ROOT = "/assets/mcyukkuri/yukkuri_presentation/";

    /** Receives the reader positioned at one model's value and must consume that value completely. */
    @FunctionalInterface
    public interface ModelReader {
        void read(String model, JsonReader in) throws IOException;
    }

    private PresentationModels() {}

    /** One model's revision from a presentation file, or null when the file has no revision for it. */
    public static JsonObject revision(String file, String model) {
        try (Reader reader = open(file)) {
            return readRevision(reader, file, model);
        } catch (IOException error) {
            throw new UncheckedIOException(file, error);
        }
    }

    private record Slice(long offset, long length) {}
    private record FileIndex(long size, long mtime, Map<String, Slice> models) {}
    private static final Map<Path, FileIndex> INDEXES = new HashMap<>();

    /** One model's revision from a presentation file under an extracted asset directory, or null when absent. */
    public static JsonObject revision(Path assets, String file, String model) throws IOException {
        Path path = assets.resolve("yukkuri_presentation/" + file + ".json").toAbsolutePath().normalize();
        FileIndex idx = index(path, file);
        Slice slice = idx.models.get(model);
        if (slice == null) return null;
        byte[] bytes = new byte[(int) slice.length];
        try (var raf = new RandomAccessFile(path.toFile(), "r")) {
            raf.seek(slice.offset);
            raf.readFully(bytes);
        }
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static FileIndex index(Path path, String file) throws IOException {
        long size = Files.size(path), mtime = Files.getLastModifiedTime(path).toMillis();
        synchronized (INDEXES) {
            var cached = INDEXES.get(path);
            if (cached != null && cached.size == size && cached.mtime == mtime) return cached;
        }
        // Scan raw UTF-8 bytes once to record exact [offset, length] of each entry under top-level "models".
        byte[] data = Files.readAllBytes(path);
        var models = new HashMap<String, Slice>();
        int format = -1;
        int n = data.length, i = 0;
        int depth = 0;
        boolean inModels = false;
        String currentKey = null;
        long valueStart = -1;
        while (i < n) {
            byte b = data[i];
            if (b == ' ' || b == '\t' || b == '\r' || b == '\n') { i++; continue; }
            if (b == '"') {
                int s = i + 1;
                i = scanStringEnd(data, s);
                if (depth == 1 && currentKey == null) {
                    currentKey = new String(data, s, i - s, StandardCharsets.UTF_8);
                } else if (depth == 2 && inModels && currentKey == null) {
                    currentKey = new String(data, s, i - s, StandardCharsets.UTF_8);
                }
                i++;
                continue;
            }
            if (b == ':') {
                i++;
                if (depth == 1 && "format".equals(currentKey)) {
                    while (i < n && (data[i] == ' ' || data[i] == '\t' || data[i] == '\r' || data[i] == '\n')) i++;
                    int numStart = i;
                    while (i < n && (data[i] >= '0' && data[i] <= '9' || data[i] == '-')) i++;
                    format = Integer.parseInt(new String(data, numStart, i - numStart, StandardCharsets.UTF_8));
                    currentKey = null;
                } else if (depth == 1 && "models".equals(currentKey)) {
                    while (i < n && (data[i] == ' ' || data[i] == '\t' || data[i] == '\r' || data[i] == '\n')) i++;
                    if (i < n && data[i] == '{') { inModels = true; depth = 2; i++; }
                    currentKey = null;
                } else if (depth == 2 && inModels && currentKey != null) {
                    while (i < n && (data[i] == ' ' || data[i] == '\t' || data[i] == '\r' || data[i] == '\n')) i++;
                    if (i < n && data[i] == '{') {
                        valueStart = i;
                        int end = skipObject(data, i);
                        models.put(currentKey, new Slice(valueStart, end - valueStart));
                        i = end;
                        currentKey = null;
                    } else {
                        currentKey = null;
                    }
                }
                continue;
            }
            if (b == ',') { currentKey = null; i++; continue; }
            if (b == '{') { depth++; i++; continue; }
            if (b == '}') {
                if (depth == 2 && inModels) inModels = false;
                depth--;
                currentKey = null;
                i++;
                continue;
            }
            i++;
        }
        checkFormat(file, format);
        var built = new FileIndex(size, mtime, models);
        synchronized (INDEXES) { INDEXES.put(path, built); }
        return built;
    }

    private static int scanStringEnd(byte[] data, int i) {
        int n = data.length;
        while (i < n) {
            byte b = data[i];
            if (b == '\\') { i += 2; continue; }
            if (b == '"') return i;
            i++;
        }
        return n;
    }

    private static int skipObject(byte[] data, int i) {
        int n = data.length, d = 0;
        while (i < n) {
            byte b = data[i];
            if (b == '"') { i = scanStringEnd(data, i + 1) + 1; continue; }
            if (b == '{') d++;
            else if (b == '}') { d--; if (d == 0) return i + 1; }
            i++;
        }
        return n;
    }

    /** Streams one presentation file, handing each model's reader to {@code consumer} one model at a time. */
    public static void each(String file, ModelReader consumer) {
        try (Reader reader = open(file)) {
            var in = new JsonReader(reader);
            int format = -1;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "format" -> format = in.nextInt();
                    case "models" -> {
                        checkFormat(file, format);
                        in.beginObject();
                        while (in.hasNext()) consumer.read(in.nextName(), in);
                        in.endObject();
                    }
                    default -> in.skipValue();
                }
            }
            in.endObject();
            checkFormat(file, format);
        } catch (IOException error) {
            throw new UncheckedIOException(file, error);
        }
    }

    /** One top-level field other than {@code models} (for example the stool contract), or null when absent. */
    public static JsonElement field(String file, String name) {
        try (Reader reader = open(file)) {
            var in = new JsonReader(reader);
            JsonElement value = null;
            int format = -1;
            in.beginObject();
            while (in.hasNext()) {
                String key = in.nextName();
                switch (key) {
                    case "format" -> format = in.nextInt();
                    case "models" -> in.skipValue();
                    default -> {
                        if (key.equals(name)) value = JsonParser.parseReader(in);
                        else in.skipValue();
                    }
                }
            }
            in.endObject();
            checkFormat(file, format);
            return value;
        } catch (IOException error) {
            throw new UncheckedIOException(file, error);
        }
    }

    private static JsonObject readRevision(Reader reader, String file, String model) throws IOException {
        var in = new JsonReader(reader);
        int format = -1;
        in.beginObject();
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "format" -> format = in.nextInt();
                case "models" -> {
                    checkFormat(file, format);
                    in.beginObject();
                    while (in.hasNext()) {
                        String id = in.nextName();
                        if (id.equals(model)) return JsonParser.parseReader(in).getAsJsonObject();
                        in.skipValue();
                    }
                    in.endObject();
                }
                default -> in.skipValue();
            }
        }
        in.endObject();
        return null;
    }

    private static void checkFormat(String file, int actual) {
        int expected = FORMATS.get(file);
        if (actual != expected) throw new IllegalStateException("Unsupported " + file + " format " + actual + " (expected " + expected + ")");
    }

    private static Reader open(String file) throws IOException {
        InputStream stream = PresentationModels.class.getResourceAsStream(ROOT + file + ".json");
        if (stream == null) throw new IOException("missing presentation resource " + file);
        return new InputStreamReader(stream, StandardCharsets.UTF_8);
    }
}
