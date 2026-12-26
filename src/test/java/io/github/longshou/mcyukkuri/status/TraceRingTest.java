package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class TraceRingTest {
    private static final String DIM = "minecraft:overworld";
    private static final String ACTOR = "00000000-0000-0000-0000-000000000001";
    private static final String FRESH = "00000000-0000-0000-0000-000000000002";

    @Test
    void evictionKeepsBaselineProfileAndMergedFullStateAtWindowStart() {
        var ring = new TraceRing();
        var profile = new JsonObject();
        profile.addProperty("species", "reimu");
        profile.addProperty("form", "reimu_adult");
        ring.add(100, DIM, ACTOR, "life", obj("in", "scope_enter"), false);
        ring.add(100, DIM, ACTOR, "pr", profile, true);
        var init = new JsonObject();
        init.add("p", vec(0, 64, 0));
        init.addProperty("behavior", "idle");
        init.addProperty("face", "neutral");
        init.addProperty("tc", 1);
        ring.add(100, DIM, ACTOR, "st", init, true);

        var delta1 = new JsonObject();
        delta1.addProperty("behavior", "walk");
        delta1.addProperty("tc", 2);
        ring.add(150, DIM, ACTOR, "st", delta1, false);

        var delta2 = new JsonObject();
        delta2.addProperty("face", "happy");
        delta2.addProperty("tc", 3);
        ring.add(400, DIM, ACTOR, "st", delta2, false);

        var delta3 = new JsonObject();
        delta3.add("p", vec(3, 64, 1));
        delta3.addProperty("tc", 4);
        ring.add(800, DIM, ACTOR, "st", delta3, false);

        ring.addLog(120, DIM, ACTOR, "[old] line before window");
        ring.addLog(420, DIM, ACTOR, "[social] reimu #1 uuid=" + ACTOR + " t=420 dim=" + DIM + " pos=0, 64, 0 hello");

        var snap = ring.snapshot(800, DIM, "meet", "meadow");
        assertEquals(400, snap.startTick());
        assertEquals(1, snap.logs().size());
        assertTrue(snap.logs().getFirst().contains("t=420"));

        assertEquals("win", snap.entries().get(0).kind());
        var pr = snap.entries().get(1);
        assertEquals("pr", pr.kind());
        assertEquals(ACTOR, pr.uuid());
        assertEquals("reimu", pr.body().get("species").getAsString());

        var baseSt = snap.entries().get(2);
        assertEquals("st", baseSt.kind());
        assertTrue(baseSt.full());
        assertEquals(400, baseSt.tick());
        assertEquals("walk", baseSt.body().get("behavior").getAsString());
        assertEquals("neutral", baseSt.body().get("face").getAsString());
        assertEquals(0.0, baseSt.body().getAsJsonArray("p").get(0).getAsDouble());

        var json = JsonParser.parseString(TraceRing.toJsonLine("mark-test", 1, "meet", baseSt)).getAsJsonObject();
        assertEquals(1, json.get("v").getAsInt());
        assertEquals("st", json.get("k").getAsString());
        assertEquals("walk", json.getAsJsonObject("st").get("behavior").getAsString());
    }

    @Test
    void departedAndFreshActorsDoNotReceiveStaleHeaders() {
        var ring = new TraceRing();
        var st = new JsonObject();
        st.addProperty("behavior", "idle");
        ring.add(10, DIM, ACTOR, "life", obj("in", "scope_enter"), false);
        ring.add(10, DIM, ACTOR, "st", st, true);
        ring.add(20, DIM, ACTOR, "life", obj("out", "killed"), false);

        ring.add(500, DIM, FRESH, "life", obj("in", "scope_enter"), false);
        ring.add(500, DIM, FRESH, "st", st, true);

        var snap = ring.snapshot(700, DIM, "mark_1", "playground");
        assertEquals(500, snap.startTick());
        assertTrue(snap.entries().stream().noneMatch(e -> ACTOR.equals(e.uuid())));
        assertFalse(snap.entries().stream().anyMatch(e -> FRESH.equals(e.uuid()) && e.kind().equals("st") && e.tick() < 500));
        assertEquals(1, snap.entries().stream().filter(e -> FRESH.equals(e.uuid()) && e.kind().equals("st")).count());
    }

    private static JsonObject obj(String key, String value) {
        var out = new JsonObject();
        out.addProperty(key, value);
        return out;
    }

    private static JsonArray vec(double x, double y, double z) {
        var arr = new JsonArray();
        arr.add(x);
        arr.add(y);
        arr.add(z);
        return arr;
    }
}
