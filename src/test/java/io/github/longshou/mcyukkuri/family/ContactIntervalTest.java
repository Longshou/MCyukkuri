package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class ContactIntervalTest {
    @Test void bothActorsObservingOneTickCannotDoubleCountIt() {
        var contact = new ContactInterval();
        assertEquals(1, contact.observe(20, true));
        assertEquals(1, contact.observe(20, true));
        assertEquals(2, contact.observe(21, true));
        assertEquals(0, contact.observe(22, false));
        assertEquals(1, contact.observe(23, true));
    }

    @Test void pausedOrChangedPartnerStartsFresh() {
        var contact = new ContactInterval();
        contact.observe(100, true);
        assertEquals(1, contact.observe(102, true));
        contact.clear();
        assertEquals(0, contact.ticks());
        assertEquals(1, contact.observe(103, true));
    }
}
