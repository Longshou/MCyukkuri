package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DebugRecordTest {
    @TempDir
    Path temp;

    @Test
    void preservesSeededMetadataAndWritesLinesAndAreas() throws IOException {
        Path sessionDir = temp.resolve("20261230-200000");
        Files.createDirectories(sessionDir);
        Files.writeString(sessionDir.resolve("session.txt"),
                "commit=abcdef1234567890\nrun=local\nworld=MCyukkuri-Museum\nstartedAt=2026-12-30T20:00:00+08:00\nareas:\n",
                StandardCharsets.UTF_8);

        try (var session = new DebugRecord.Session(sessionDir)) {
            session.serverStart("MCyukkuri-Museum");
            session.recordArea("life_woodland", "woodland", 120L);
            session.recordArea("life_pond", "pond", 480L);
            session.enqueue(DebugRecord.Kind.TRACE, "{\"k\":\"win\",\"scene\":\"life_woodland\"}");
            session.enqueue(DebugRecord.Kind.CLIENT, "{\"k\":\"pl\",\"t\":120}");
            session.enqueueFault("[drawn] slide reimu #7 uuid=u1 t=120");
            session.serverStop();
        }

        String text = Files.readString(sessionDir.resolve("session.txt"), StandardCharsets.UTF_8);
        assertTrue(text.contains("commit=abcdef1234567890\n"));
        assertTrue(text.contains("run=local\n"));
        assertTrue(text.contains("world=MCyukkuri-Museum\n"));
        assertTrue(text.contains("startedAt=2026-12-30T20:00:00+08:00\n"));
        assertTrue(text.contains("endedAt="));
        assertTrue(text.contains("woodland / life_woodland (tick=120)"));
        assertTrue(text.contains("pond / life_pond (tick=480)"));
        assertTrue(text.contains("traceLines=1\n"));
        assertTrue(text.contains("clientLines=2\n"));
        assertTrue(text.contains("faults=1\n"));

        var trace = Files.readAllLines(sessionDir.resolve("trace.jsonl"), StandardCharsets.UTF_8);
        assertEquals(1, trace.size());
        assertEquals("life_woodland", JsonParser.parseString(trace.get(0)).getAsJsonObject().get("scene").getAsString());

        var client = Files.readAllLines(sessionDir.resolve("client.jsonl"), StandardCharsets.UTF_8);
        assertEquals(2, client.size());
        assertEquals("pl", JsonParser.parseString(client.get(0)).getAsJsonObject().get("k").getAsString());
        var fault = JsonParser.parseString(client.get(1)).getAsJsonObject();
        assertEquals("fault", fault.get("k").getAsString());
        assertTrue(fault.get("line").getAsString().contains("[drawn] slide reimu #7"));
    }
}
