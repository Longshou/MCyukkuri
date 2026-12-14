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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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

    /** One model's revision from a presentation file under an extracted asset directory, or null when absent. */
    public static JsonObject revision(Path assets, String file, String model) throws IOException {
        try (Reader reader = Files.newBufferedReader(assets.resolve("yukkuri_presentation/" + file + ".json"), StandardCharsets.UTF_8)) {
            return readRevision(reader, file, model);
        }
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
