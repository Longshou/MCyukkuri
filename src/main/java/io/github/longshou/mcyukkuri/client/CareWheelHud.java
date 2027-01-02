package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.interaction.CareWheel;
import io.github.longshou.mcyukkuri.interaction.WheelGeometry;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.interaction.WheelSnapshot;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The care wheel as a HUD overlay (not a screen: the player keeps moving, the world is not dimmed, the camera is frozen by
 * {@link CareWheelClient}). The wheel key is held: the mouse moves a virtual pointer from the centre, the category under it fans out its
 * actions at once, and releasing the key runs the action under the pointer. Releasing on the dead zone, a category or empty ring chooses
 * nothing; the wheel closes with the key in every case. Where the wheel leads to another one (the roll call, a pet of it, the yard, the
 * full wheel), resting the pointer there a moment brings that one up in its place, under the same press.
 * The middle stays open so the body and its face are seen; what is chosen follows the mouse's travel and direction alone, apart from the
 * drawn radii ({@link WheelGeometry}). What is offered is the server's {@link WheelSnapshot}.
 */
final class CareWheelHud {
    private static final double GAP = 1.4;
    /** How fast the pointer follows the mouse (travel units per GUI pixel of mouse travel, before the window's own factor). */
    private static final double GAIN = 1.25;
    /** Ticks a wheel waits for the server's answer before it gives up (the server may answer with a message only). */
    private static final int WAIT_TICKS = 40;
    /** Ticks the pointer rests on an entry that leads to another wheel before that one comes up. */
    private static final int REST_TICKS = 7;
    private static final Set<String> DANGER = Set.of("discipline", "cold", "flick", "dislike", "lay_down");

    /** One action as drawn: the key sent on release, its refusal reason (empty when it can be done) and what the player reads. */
    private record Slot(String key, String reason, Component label, String icon, Component explain, boolean running, boolean unlearned) {
        boolean enabled() { return reason.isEmpty(); }
        /** Leads to another wheel instead of doing something. */
        boolean leads() {
            return key.equals(WheelService.ROLL_CALL) || key.equals(WheelService.YARD) || key.equals(CareWheel.FULL_WHEEL)
                    || key.startsWith(WheelService.PET_PREFIX);
        }
    }

    /** One sector: a category with its actions (none when it has nothing to offer), or in a one-ring mode a single direct action. */
    private record Sector(String key, Component label, String icon, List<Slot> slots) {}

    private static CareWheelHud current;

    private int entityId;
    private Component target;
    /** Null while the wheel waits for the server's answer (placeholder). */
    private CareWheel.Mode mode;
    private WheelSnapshot.About about = WheelSnapshot.About.NONE;
    private List<Sector> sectors = List.of();
    private int[] sizes = new int[0];
    private int open = -1;
    /** The pointer in travel units from the wheel centre. */
    private double px, py;
    private double lastMouseX, lastMouseY;
    private WheelGeometry.Hit hit = WheelGeometry.Hit.NONE;
    private int age, rested;

    private CareWheelHud(int entityId, Component target) {
        this.entityId = entityId;
        this.target = target;
        var mouse = Minecraft.getInstance().mouseHandler;
        lastMouseX = mouse.xpos();
        lastMouseY = mouse.ypos();
    }

    static boolean active() { return current != null; }

    /** The key went down: the wheel shows at once, empty, until the server answers. */
    static void begin(int entityId, Component target) { current = new CareWheelHud(entityId, target); }

    static void close() { close(true); }

    private static void close(boolean notify) {
        var hud = current;
        current = null;
        // Also sent from a yard wheel: a pet picked from it may already be waiting while this wheel still shows NO_TARGET.
        if (notify && hud != null && Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new WheelPayload.Close(hud.entityId));
        }
    }

    /** Closes the awaiting wheel right away when its target disappeared before the server's answer arrived. */
    static void closeIfAwaiting(int entityId) {
        var hud = current;
        if (hud != null && hud.awaiting() && hud.entityId == entityId) close();
    }

    /** The server's answer fills the placeholder matching this target (ignores stale answers from an earlier press). */
    static void answer(WheelPayload.Sync sync, Component target) {
        var hud = current;
        if (hud == null || hud.mode != null || sync.entityId() != hud.entityId) return;
        hud.entityId = sync.entityId();
        hud.target = target;
        hud.mode = sync.snapshot().mode();
        hud.about = sync.snapshot().about();
        hud.build(sync.snapshot());
        hud.refreshHit();
    }

    private boolean awaiting() { return mode == null; }

    /**
     * For the recorder's hand ({@link FirstPersonDirector}): the points, in travel units from the centre, it moves through to reach this
     * action on the open wheel (out far in its category's direction, then to the entry); null while it is not there.
     */
    static double[][] places(String key) {
        var hud = current;
        if (hud == null || hud.awaiting()) return null;
        double reach = WheelGeometry.MAX - 4;
        for (int i = 0; i < hud.sectors.size(); i++) {
            var slots = hud.sectors.get(i).slots();
            double mid = WheelGeometry.sectorMid(i, hud.sectors.size());
            for (int j = 0; j < slots.size(); j++)
                if (slots.get(j).key().equals(key))
                    return new double[][]{polar(mid, reach), polar(hud.mode.categories ? WheelGeometry.fanMid(mid, slots.size(), j) : mid, reach)};
        }
        return null;
    }

    private static double[] polar(double degrees, double radius) {
        return new double[]{radius * Math.cos(Math.toRadians(degrees)), radius * Math.sin(Math.toRadians(degrees))};
    }

    /** For the recorder's hand: the pointer is here now. */
    static void steer(double x, double y) {
        if (current == null) return;
        current.px = x;
        current.py = y;
        current.refreshHit();
    }

    private void build(WheelSnapshot snapshot) {
        var list = new ArrayList<Sector>();
        for (var view : snapshot.views()) {
            var slots = new ArrayList<Slot>();
            for (var entry : view.entries()) slots.add(slot(entry));
            list.add(mode.categories
                    ? new Sector(view.key(), Component.translatable("wheel.mcyukkuri.group." + view.key()), view.key(), slots)
                    : new Sector(view.key(), slots.get(0).label(), slots.get(0).icon(), slots));
        }
        // Where the wheel leads to the pet's profile, or a yard wheel to the roll call and back, is an item like any other.
        switch (mode) {
            case PET -> list.add(synthetic(WheelService.PROFILE, true));
            case BOUND, PINNED, PENANCE, SUSPECTED, SERVING -> list.add(synthetic(WheelService.PROFILE, false));
            case YARD -> { if (snapshot.entries().size() > 1) list.add(synthetic(WheelService.ROLL_CALL, false)); }
            case ROLLCALL -> list.add(synthetic(WheelService.YARD, false));
            default -> { }
        }
        sectors = List.copyOf(list);
        sizes = sectors.stream().mapToInt(sector -> sector.slots().size()).toArray();
    }

    private static Sector synthetic(String key, boolean category) {
        var slot = new Slot(key, "", Component.translatable("wheel.mcyukkuri.label." + key), key, explain(key), false, false);
        return new Sector(key, category ? Component.translatable("wheel.mcyukkuri.group." + key) : slot.label(), key, List.of(slot));
    }

    /** The one line said about an action whose effect its name does not make plain, null for the others. */
    private static Component explain(String labelKey) {
        String key = "wheel.mcyukkuri.tip." + labelKey;
        return I18n.exists(key) ? Component.translatable(key) : null;
    }

    private Slot slot(WheelSnapshot.Entry entry) {
        if (mode == CareWheel.Mode.ROLLCALL) {
            // A roll-call sector reads as the pet's name with the way it lies from where the player looks; nothing more is known here.
            var pet = Minecraft.getInstance().level.getEntity(Integer.parseInt(entry.key().substring(WheelService.PET_PREFIX.length())));
            var label = Component.literal(entry.label() + " ").append(pet == null ? Component.literal("?") : pet.getDisplayName());
            return new Slot(entry.key(), "", label, "pet", Component.translatable("wheel.mcyukkuri.hint.rollcall"), false, false);
        }
        // An item whose action follows the pet's state (CareWheel.actsAs: 翻滚 on a pet already laid out) reads as the action
        // the click runs now, on the same key and icon.
        String labelKey = entry.label().isEmpty() ? CareWheel.labelKey(mode, entry.key()) : entry.label();
        return new Slot(entry.key(), entry.reason(), Component.translatable("wheel.mcyukkuri.label." + labelKey), entry.key(), explain(labelKey),
                entry.running(), entry.unlearned());
    }

    // pointer and release

    /** The mouse's travel is scaled by the window's height, so the same sweep of the hand reaches the same place at any GUI size. */
    private static double travelScale() {
        return Mth.clamp(Minecraft.getInstance().getWindow().getGuiScaledHeight() * 0.34 / 118, 0.55, 1.7);
    }

    /** GUI pixels per drawn unit: full size on a window 360 high, and always room for the title and the bottom line around the ring. */
    private static double drawnScale(int height) {
        return Math.min(height / 360.0, (height / 2.0 - 28) / WheelGeometry.ACTION_TO);
    }

    /** Moves the pointer by the mouse travel since last looked (the cursor is grabbed, so its position runs on without bounds). */
    private void movePointer() {
        var mc = Minecraft.getInstance();
        var mouse = mc.mouseHandler;
        double dx = mouse.xpos() - lastMouseX, dy = mouse.ypos() - lastMouseY;
        lastMouseX = mouse.xpos();
        lastMouseY = mouse.ypos();
        if (!mouse.isMouseGrabbed() || mc.getWindow().getScreenWidth() == 0) return;
        double toTravel = GAIN * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth() / travelScale();
        px += dx * toTravel;
        py += dy * toTravel;
        double length = Math.hypot(px, py), max = WheelGeometry.MAX;
        if (length > max) {
            px *= max / length;
            py *= max / length;
        }
        refreshHit();
    }

    private void refreshHit() {
        hit = WheelGeometry.hit(px, py, sizes, open, !awaiting() && mode.categories);
        if (hit.kind() != WheelGeometry.Kind.NONE) open = hit.group();
    }

    /** Once per client tick: follows the pointer, brings up the wheel it rests on and carries out the release. */
    static void tick() {
        var hud = current;
        if (hud == null) return;
        var mc = Minecraft.getInstance();
        // Losing focus lets go of every key (GLFW sends the releases): that is not a choice.
        if (mc.player == null || mc.level == null || mc.screen != null || !mc.isWindowActive() && !Boolean.getBoolean("mcyukkuri.capture")) {
            close();
            return;
        }
        // Close immediately if the target died or unloaded while the wheel was open.
        if (hud.entityId != WheelService.NO_TARGET) {
            var entity = mc.level.getEntity(hud.entityId);
            if (entity == null || !entity.isAlive() || entity.isRemoved()) {
                close();
                return;
            }
        }
        hud.age++;
        var before = hud.chosen();
        hud.movePointer();
        var slot = hud.chosen();
        if (!CareWheelClient.KEY.isDown()) {
            // Released before the server answered: nothing was chosen.
            hud.release(slot);
            return;
        }
        if (hud.awaiting()) {
            if (hud.age > WAIT_TICKS) close();
            return;
        }
        hud.rested = slot != null && slot == before && slot.leads() ? hud.rested + 1 : 0;
        if (hud.rested >= REST_TICKS) hud.follow(slot);
    }

    /** The entry under the pointer, null on the dead zone, a category or empty ring. */
    private Slot chosen() {
        return hit.kind() == WheelGeometry.Kind.ENTRY ? sectors.get(hit.group()).slots().get(hit.entry()) : null;
    }

    /** The key came up: the action under the pointer runs, anything else chooses nothing; the wheel is gone. */
    private void release(Slot slot) {
        if (!awaiting()) ClientConfig.wheelUsed();
        if (slot == null || slot.leads()) {
            close();
            return;
        }
        if (!slot.enabled()) {
            Minecraft.getInstance().player.displayClientMessage(Component.translatable("operation.mcyukkuri.refuse." + slot.reason()), true);
            close();
            return;
        }
        int body = entityId;
        String key = slot.key();
        Runnable act = () -> PacketDistributor.sendToServer(new WheelPayload.Act(body, key));
        // What a hand does at the body waits until the hand is there.
        var kind = key.equals(CareAction.FLICK.key()) ? HandTouch.Kind.FLICK : key.equals(CareAction.TAKE_ACCESSORY.key()) ? HandTouch.Kind.DRESS : null;
        if (kind == null || HandHoldClient.held() != null || !(Minecraft.getInstance().level.getEntity(body) instanceof YukkuriEntity pet)
                || !PetTouchClient.reach(pet, kind, ItemStack.EMPTY, act)) act.run();
        close(false);
    }

    /** The pointer rested on an entry that leads to another wheel: the server answers with it, and it takes this one's place under the same press. */
    private void follow(Slot slot) {
        PacketDistributor.sendToServer(new WheelPayload.Act(entityId, slot.key()));
        int next = slot.key().equals(CareWheel.FULL_WHEEL) ? entityId
                : slot.key().startsWith(WheelService.PET_PREFIX) ? Integer.parseInt(slot.key().substring(WheelService.PET_PREFIX.length()))
                : WheelService.NO_TARGET;
        current = new CareWheelHud(next, target);
    }

    // drawing

    static void render(GuiGraphics g, DeltaTracker delta) {
        var hud = current;
        if (hud != null) hud.draw(g);
    }

    private void draw(GuiGraphics g) {
        movePointer();
        var font = Minecraft.getInstance().font;
        int w = g.guiWidth(), h = g.guiHeight();
        double f = drawnScale(h), cx = w / 2.0, cy = h / 2.0;
        double outer = (mode == null || mode.categories ? WheelGeometry.ACTION_TO : WheelGeometry.SINGLE_TO) * f;
        Slot over = null;
        Component onCategory = null;
        if (awaiting()) {
            for (int i = 0; i < 7; i++) {
                double mid = WheelGeometry.sectorMid(i, 7), half = 180.0 / 7 - GAP;
                sector(g, cx, cy, WheelGeometry.CATEGORY_FROM * f, WheelGeometry.CATEGORY_TO * f, mid - half, mid + half, WheelPalette.FILL_GHOST);
            }
        }
        int count = sectors.size();
        for (int i = 0; i < count; i++) {
            var sector = sectors.get(i);
            double mid = WheelGeometry.sectorMid(i, count), half = 180.0 / count - GAP;
            if (!mode.categories) {
                var slot = sector.slots().get(0);
                boolean here = hit.kind() == WheelGeometry.Kind.ENTRY && hit.group() == i;
                if (here) over = slot;
                item(g, slot, here, cx, cy, WheelGeometry.CATEGORY_FROM * f, WheelGeometry.SINGLE_TO * f, mid, half);
                continue;
            }
            double from = WheelGeometry.CATEGORY_FROM * f, to = WheelGeometry.CATEGORY_TO * f;
            boolean empty = sector.slots().isEmpty(), opened = open == i && !empty;
            boolean here = hit.kind() == WheelGeometry.Kind.GROUP && hit.group() == i;
            sector(g, cx, cy, from, to, mid - half, mid + half, empty ? WheelPalette.FILL_GREY
                    : opened ? WheelPalette.FILL_OPEN : DANGER.contains(sector.key()) ? WheelPalette.FILL_DANGER : WheelPalette.FILL);
            if (opened) outline(g, cx, cy, from, to, mid - half, mid + half);
            if (sector.slots().stream().anyMatch(Slot::running))
                sector(g, cx, cy, from, from + 3, mid - half, mid + half, WheelPalette.FILL_RUNNING);
            badge(g, font, sector.label(), sector.icon(), cx, cy, (from + to) / 2, mid, !empty,
                    empty ? WheelPalette.TEXT_GREY : opened ? WheelPalette.NAME : WheelPalette.TEXT, true, false);
            if (here && empty)
                onCategory = Component.translatable(sector.key().equals("wear") ? "wheel.mcyukkuri.empty.wear" : "wheel.mcyukkuri.empty", sector.label());
            if (!opened) continue;
            int entries = sector.slots().size();
            for (int j = 0; j < entries; j++) {
                var slot = sector.slots().get(j);
                boolean on = hit.kind() == WheelGeometry.Kind.ENTRY && hit.group() == i && hit.entry() == j;
                if (on) over = slot;
                item(g, slot, on, cx, cy, WheelGeometry.ACTION_FROM * f, WheelGeometry.ACTION_TO * f, WheelGeometry.fanMid(mid, entries, j),
                        WheelGeometry.fanStep(entries) / 2 - GAP / 2);
            }
        }
        // Nothing stands in the middle but the pointer's dot on the inner rim, in its direction.
        double reach = Math.hypot(px, py);
        if (!awaiting() && reach >= WheelGeometry.DEAD) {
            double rim = (WheelGeometry.CATEGORY_FROM - 5) * f, dx = cx + px / reach * rim, dy = cy + py / reach * rim;
            sector(g, dx, dy, 0, 3.5, 0, 360, WheelPalette.EDGE_DOT);
            sector(g, dx, dy, 0, 2.5, 0, 360, WheelPalette.NAME);
        }
        title(g, font, cy, outer);
        bottom(g, font, over, onCategory);
    }

    private void item(GuiGraphics g, Slot slot, boolean over, double cx, double cy, double from, double to, double mid, double half) {
        var font = Minecraft.getInstance().font;
        sector(g, cx, cy, from, to, mid - half, mid + half, slotFill(slot, over));
        if (over && slot.leads()) sector(g, cx, cy, to - 3, to, mid - half, mid - half + 2 * half * Math.min(1, rested / (double) REST_TICKS), WheelPalette.NAME);
        double radius = (from + to) / 2;
        badge(g, font, slot.label(), slot.icon(), cx, cy, radius, mid, slot.enabled(),
                !slot.enabled() ? WheelPalette.TEXT_GREY : over ? WheelPalette.TEXT_HOVER : WheelPalette.TEXT, !over, over && slot.enabled());
        if (slot.unlearned()) {
            double rad = Math.toRadians(mid), x = cx + radius * Math.cos(rad), y = cy + radius * Math.sin(rad);
            // Over the icon, or under the label in the lower half of the ring: either way towards the outer edge.
            g.drawCenteredString(font, Component.translatable("wheel.mcyukkuri.unlearned"), (int) Math.round(x),
                    (int) Math.round(Math.sin(rad) > .3 ? y + 13 : y - 23), WheelPalette.MARK);
        }
    }

    /** Whose the individual is and how it is, top left. */
    private void title(GuiGraphics g, Font font, double cy, double outer) {
        Component head;
        if (entityId == WheelService.NO_TARGET) {
            if (awaiting()) return;
            head = Component.translatable("wheel.mcyukkuri.mode." + mode.name().toLowerCase(Locale.ROOT));
        } else {
            var name = target.copy().withColor(WheelPalette.NAME & 0xffffff);
            head = mode == null ? name
                    : mode == CareWheel.Mode.PET || mode == CareWheel.Mode.FREE || mode == CareWheel.Mode.OTHER
                    ? name.append(Component.literal(" · ").append(Component.translatable(about.whose())).withColor(WheelPalette.TEXT & 0xffffff))
                    : Component.translatable("wheel.mcyukkuri.mode." + mode.name().toLowerCase(Locale.ROOT), name);
        }
        var state = Component.empty();
        for (int i = 0; i < about.state().size(); i++) {
            if (i > 0) state.append(" · ");
            state.append(Component.translatable(about.state().get(i)));
        }
        // Wrapped to the room left of the ring at the height the panel reaches.
        double dy = cy - 52, chord = dy < outer ? Math.sqrt(outer * outer - dy * dy) : 0;
        int room = Math.max(64, (int) (g.guiWidth() / 2.0 - chord) - 18);
        var lines = new ArrayList<>(font.split(head, room));
        if (!about.state().isEmpty()) lines.addAll(font.split(state, room));
        int width = 0;
        for (var line : lines) width = Math.max(width, font.width(line));
        g.fill(6, 6, 16 + width, 11 + lines.size() * 11, WheelPalette.STRIP);
        g.renderOutline(6, 6, width + 10, 5 + lines.size() * 11, WheelPalette.CARD_EDGE);
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), 11, 10 + i * 11, WheelPalette.TEXT);
    }

    /** One line about what the pointer is on, where the hotbar stands otherwise. */
    private void bottom(GuiGraphics g, Font font, Slot over, Component onCategory) {
        Component text;
        if (over == null) {
            text = onCategory != null ? onCategory : Component.translatable("wheel.mcyukkuri.hint." + (awaiting() ? "wait" : "hold"));
        } else if (!over.enabled()) {
            text = over.label().copy().append("　").append(Component.translatable("operation.mcyukkuri.refuse." + over.reason()));
        } else if (over.running()) {
            text = over.label().copy().append("　").append(Component.translatable("wheel.mcyukkuri.running",
                    Minecraft.getInstance().options.keyUse.getTranslatedKeyMessage()));
        } else {
            text = over.explain() == null ? over.label() : over.label().copy().append("：").append(over.explain());
        }
        var lines = font.split(text, g.guiWidth() - 20);
        int width = 0;
        for (var line : lines) width = Math.max(width, font.width(line));
        int top = g.guiHeight() - 5 - lines.size() * 10;
        g.fill((g.guiWidth() - width) / 2 - 5, top - 2, (g.guiWidth() + width) / 2 + 5, g.guiHeight() - 3, WheelPalette.STRIP);
        for (int i = 0; i < lines.size(); i++)
            g.drawString(font, lines.get(i), (g.guiWidth() - font.width(lines.get(i))) / 2, top + i * 10, WheelPalette.TEXT);
    }

    private static int slotFill(Slot slot, boolean over) {
        if (!slot.enabled()) return WheelPalette.FILL_GREY;
        boolean danger = DANGER.contains(slot.key());
        if (over) return danger ? WheelPalette.FILL_DANGER_HOVER : WheelPalette.FILL_HOVER;
        if (slot.running()) return WheelPalette.FILL_RUNNING;
        return danger ? WheelPalette.FILL_DANGER : WheelPalette.FILL;
    }

    /** A 16x16 sprite over its label at the font's full size, centred on a point of the ring. */
    private static void badge(GuiGraphics g, Font font, Component label, String icon, double cx, double cy, double radius, double degrees,
            boolean live, int color, boolean shadow, boolean ground) {
        double rad = Math.toRadians(degrees);
        int x = (int) Math.round(cx + radius * Math.cos(rad)), y = (int) Math.round(cy + radius * Math.sin(rad));
        // Ends where the label begins: dark text on the dark ground would be lost.
        if (ground) sector(g, x, y - 5.5, 0, 9.5, 0, 360, WheelPalette.ICON_GROUND);
        RenderSystem.enableBlend();
        if (!live) g.setColor(1, 1, 1, .4f);
        g.blit(MCYukkuri.id("textures/gui/wheel/" + (icon.equals("roll") ? "lay_down" : icon) + ".png"), x - 8, y - 13, 0, 0, 16, 16, 16, 16);
        g.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        g.drawString(font, label, x - font.width(label) / 2, y + 4, color, shadow);
    }

    private static void outline(GuiGraphics g, double cx, double cy, double from, double to, double a0, double a1) {
        double edge = Math.toDegrees(1.2 / ((from + to) / 2));
        sector(g, cx, cy, from, from + 1.2, a0, a1, WheelPalette.LINE);
        sector(g, cx, cy, to - 1.2, to, a0, a1, WheelPalette.LINE);
        sector(g, cx, cy, from, to, a0, a0 + edge, WheelPalette.LINE);
        sector(g, cx, cy, from, to, a1 - edge, a1, WheelPalette.LINE);
    }

    /** A filled ring sector around (cx, cy), degrees clockwise from the right; radius 0 makes a pie slice or, over 360 degrees, a disc. */
    private static void sector(GuiGraphics g, double cx, double cy, double from, double to, double a0, double a1, int color) {
        int steps = Math.max(2, (int) Math.ceil((a1 - a0) / 4));
        var pose = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= steps; i++) {
            double rad = Math.toRadians(a0 + (a1 - a0) * i / steps);
            double cos = Math.cos(rad), sin = Math.sin(rad);
            buffer.addVertex(pose, (float) (cx + to * cos), (float) (cy + to * sin), 0).setColor(color);
            buffer.addVertex(pose, (float) (cx + from * cos), (float) (cy + from * sin), 0).setColor(color);
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }
}
