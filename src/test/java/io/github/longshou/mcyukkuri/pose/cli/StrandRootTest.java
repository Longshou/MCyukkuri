package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.pose.Rig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * A braid or side lock grows where it grows: every clip of every form moves it by turning its joints and never by carrying its root over the head, which
 * looks as if it were cut off and set down elsewhere. A strand that touches the body or the ground a little is the smaller fault.
 */
class StrandRootTest {
    private static final List<String> ROOTS = List.of("hand_left", "hand_right", "sideburn_left", "sideburn_right");
    /** How far a root may stand off its place (model units). */
    private static final float ROOTED = .05f;
    /** In the rump dance the skin of the temple itself twists under the hat, and the root rides on it. */
    private static final String TWISTS = "rump_dance";

    @Test void noClipCarriesARootOverTheHead() throws Exception {
        var assets = Path.of(StrandRootTest.class.getResource("/assets/mcyukkuri/yukkuri/reimu.json").toURI()).getParent().getParent();
        var carried = new TreeSet<String>();
        int clips = 0;
        List<Path> files;
        try (var list = Files.list(assets.resolve("yukkuri"))) { files = list.sorted().toList(); }
        for (var file : files) {
            if (!JsonParser.parseString(Files.readString(file)).getAsJsonObject().has("bones")) continue;
            String form = file.getFileName().toString().replace(".json", "");
            var data = new OfflineModel(assets, form).data;
            var bones = Rig.bones(data.getAsJsonArray("bones"));
            var rest = new HashMap<Integer, float[]>();
            for (var track : positions(data.getAsJsonObject("clips").getAsJsonObject("idle"), bones)) rest.putIfAbsent((int) track[0], track);
            for (var clip : data.getAsJsonObject("clips").entrySet()) {
                clips++;
                if (clip.getKey().startsWith(TWISTS)) continue;
                float off = 0;
                for (var key : positions(clip.getValue().getAsJsonObject(), bones)) {
                    var home = rest.getOrDefault((int) key[0], new float[4]);
                    off = Math.max(off, (float) Math.sqrt(Math.pow(key[1] - home[1], 2) + Math.pow(key[2] - home[2], 2) + Math.pow(key[3] - home[3], 2)));
                }
                if (off > ROOTED) carried.add(clip.getKey() + " " + form + " " + off);
            }
        }
        System.out.println("StrandRoot " + clips + " clips, " + carried.size() + " that carry a root");
        assertTrue(clips > 1000 && carried.isEmpty(), () -> "clips that carry the root of a strand over the head (model units): " + carried);
    }

    /** Every position key of a strand's root: its bone, then x, y and z. */
    private static List<float[]> positions(JsonObject clip, Rig.Bone[] bones) {
        var out = new ArrayList<float[]>();
        for (var raw : clip.getAsJsonArray("tracks")) {
            var track = raw.getAsJsonObject();
            int bone = track.get("bone").getAsInt();
            if (!track.get("channel").getAsString().equals("position") || !ROOTS.contains(bones[bone].name)) continue;
            for (var key : track.getAsJsonArray("keys")) {
                var row = Rig.floats(key.getAsJsonArray());
                out.add(new float[]{bone, row[1], row[2], row[3]});
            }
        }
        return out;
    }
}
