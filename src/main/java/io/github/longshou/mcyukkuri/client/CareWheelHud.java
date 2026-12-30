package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.interaction.CareWheel;
import io.github.longshou.mcyukkuri.interaction.WheelGeometry;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.interaction.WheelSnapshot;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.registry.ModItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The care wheel as a translucent HUD overlay (not a screen: the player keeps moving, the world is not dimmed, the camera is frozen by
 * {@link CareWheelClient}). The wheel key is held: the mouse moves a virtual pointer from the centre, the category under it fans out its
 * actions at once, and releasing the key runs the action under the pointer. Releasing on the dead zone, a category or empty ring chooses
 * nothing; the wheel closes with the key in every case. Where the wheel leads to another one (the roll call, a pet of it, the yard, the
 * full wheel), resting the pointer there a moment brings that one up in its place, under the same press.
 * All layout and hit testing is {@link WheelGeometry}, drawn at a scale that follows the window; what is offered is the server's
 * {@link WheelSnapshot}. The wheel appears at once as a placeholder and fills in when the server answers.
 */
final class CareWheelHud {
    private static final int TEXT = WheelPalette.TEXT, TEXT_GREY = WheelPalette.TEXT_GREY, TEXT_HOVER = WheelPalette.TEXT_HOVER, CAPTION = WheelPalette.CAPTION, NAME = WheelPalette.NAME;
    private static final int FILL = WheelPalette.FILL, FILL_OPEN = WheelPalette.FILL_OPEN, FILL_GREY = WheelPalette.FILL_GREY, FILL_HOVER = WheelPalette.FILL_HOVER, FILL_GHOST = WheelPalette.FILL_GHOST;
    private static final int FILL_DANGER = WheelPalette.FILL_DANGER, FILL_DANGER_HOVER = WheelPalette.FILL_DANGER_HOVER, FILL_ACCENT = WheelPalette.FILL_ACCENT, FILL_DEAD = WheelPalette.FILL_DEAD;
    private static final int LINE = WheelPalette.LINE;
    private static final double GAP = 1.4;
    /** How fast the pointer follows the mouse (design units per GUI pixel of mouse travel, before the wheel's own scale). */
    private static final double GAIN = 1.25;
    /** Ticks a wheel waits for the server's answer before it gives up (the server may answer with a message only). */
    private static final int WAIT_TICKS = 40;
    /** Ticks the pointer rests on an entry that leads to another wheel before that one comes up. */
    private static final int REST_TICKS = 7;
    private static final Set<String> DANGER = Set.of("discipline", "cold", "flick", "dislike", "lay_down");

    /** One action as drawn: the key sent on release, its refusal reason (empty when it can be done) and what the player reads. */
    private record Slot(String key, String reason, Component label, ItemStack icon, Component tip, boolean running) {
        boolean enabled() { return reason.isEmpty(); }
        /** Leads to another wheel instead of doing something. */
        boolean leads() {
            return key.equals(WheelService.ROLL_CALL) || key.equals(WheelService.YARD) || key.equals(CareWheel.FULL_WHEEL)
                    || key.startsWith(WheelService.PET_PREFIX);
        }
    }

    /** One sector: a category with its actions, or in a one-ring mode a single direct action. */
    private record Sector(String key, Component label, ItemStack icon, List<Slot> slots) {}

    private static final Map<String, ItemStack> ICONS = Map.ofEntries(
            Map.entry("rub", new ItemStack(Items.WHEAT)), Map.entry("praise", new ItemStack(Items.COOKIE)),
            Map.entry("lift", new ItemStack(Items.SADDLE)), Map.entry("ask", new ItemStack(Items.PAPER)),
            Map.entry("ask_good", new ItemStack(Items.WRITABLE_BOOK)), Map.entry("question", new ItemStack(Items.SPYGLASS)),
            Map.entry("decline_event", new ItemStack(Items.BARRIER)), Map.entry("cold", new ItemStack(Items.GOAT_HORN)),
            Map.entry("flick", new ItemStack(Items.SNOWBALL)), Map.entry("dislike", new ItemStack(Items.COBWEB)),
            Map.entry("lay_down", new ItemStack(Items.HAY_BLOCK)),
            Map.entry("sing", new ItemStack(Items.NOTE_BLOCK)), Map.entry("exercise", new ItemStack(Items.LEATHER_BOOTS)),
            Map.entry("lie_command", new ItemStack(Items.WHITE_CARPET)), Map.entry("show_rump", new ItemStack(Items.MELON_SLICE)),
            Map.entry("remove_badge", new ItemStack(Items.NAME_TAG)), Map.entry("take_accessory", new ItemStack(Items.SHEARS)),
            Map.entry("unwrap", new ItemStack(Items.WHITE_WOOL)), Map.entry("remove_raincoat", new ItemStack(ModItems.RAINCOAT.get())),
            Map.entry("release", new ItemStack(Items.LEVER)),
            Map.entry("allow_eat", new ItemStack(Items.APPLE)), Map.entry(WheelService.HAIL, new ItemStack(Items.SUNFLOWER)),
            Map.entry("adopt", new ItemStack(Items.CAKE)),
            Map.entry("cmd_come", new ItemStack(Items.BELL)), Map.entry("cmd_follow", new ItemStack(Items.LEAD)),
            Map.entry("cmd_stay", new ItemStack(Items.ANVIL)), Map.entry("cmd_point", new ItemStack(Items.SPECTRAL_ARROW)),
            Map.entry("cmd_nest", new ItemStack(Items.WHITE_BED)),
            Map.entry(WheelService.PROFILE, new ItemStack(Items.BOOK)),
            Map.entry(CareWheel.FULL_WHEEL, new ItemStack(Items.MAP)),
            Map.entry(WheelService.ROLL_CALL, new ItemStack(Items.BELL)), Map.entry(WheelService.YARD, new ItemStack(Items.COMPASS)),
            // categories
            Map.entry("warm", new ItemStack(Items.HONEY_BOTTLE)), Map.entry("talk", new ItemStack(Items.WRITABLE_BOOK)),
            Map.entry("discipline", new ItemStack(Items.BLAZE_ROD)), Map.entry("command", new ItemStack(Items.BELL)),
            Map.entry("play", new ItemStack(Items.NOTE_BLOCK)), Map.entry("wear", new ItemStack(Items.WHITE_WOOL)));

    private static CareWheelHud current;

    private int entityId;
    private Component target;
    /** Null while the wheel waits for the server's answer (placeholder). */
    private CareWheel.Mode mode;
    private List<Sector> sectors = List.of();
    private int[] sizes = new int[0];
    private int open = -1;
    /** The pointer in design units from the wheel centre. */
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
        hud.build(sync.snapshot());
        hud.refreshHit();
    }

    private boolean awaiting() { return mode == null; }

    /**
     * For the recorder's hand ({@link FirstPersonDirector}): the category and the entry of this action on the open wheel, in design units from
     * its centre; null while it is not there.
     */
    static double[][] places(String key) {
        var hud = current;
        if (hud == null || hud.awaiting()) return null;
        double inner = (WheelGeometry.INNER_FROM + WheelGeometry.INNER_TO) / 2, outer = (WheelGeometry.OUTER_FROM + WheelGeometry.OUTER_TO) / 2;
        for (int i = 0; i < hud.sectors.size(); i++) {
            var slots = hud.sectors.get(i).slots();
            double mid = WheelGeometry.sectorMid(i, hud.sectors.size());
            for (int j = 0; j < slots.size(); j++)
                if (slots.get(j).key().equals(key))
                    return new double[][]{polar(mid, inner), polar(hud.mode.categories ? WheelGeometry.fanMid(mid, slots.size(), j) : mid, outer)};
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
                    ? new Sector(view.key(), Component.translatable("wheel.mcyukkuri.group." + view.key()), icon(view.key()), slots)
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
        var slot = new Slot(key, "", Component.translatable("wheel.mcyukkuri.label." + key), icon(key), Component.translatable("wheel.mcyukkuri.tip." + key), false);
        return new Sector(key, category ? Component.translatable("wheel.mcyukkuri.group." + key) : slot.label(), slot.icon(), List.of(slot));
    }

    private static ItemStack icon(String key) { return ICONS.getOrDefault(key, new ItemStack(Items.PAPER)); }

    private Slot slot(WheelSnapshot.Entry entry) {
        if (mode == CareWheel.Mode.ROLLCALL) {
            // A roll-call sector reads as the pet's name with the way it lies from where the player looks; nothing more is known here.
            var pet = Minecraft.getInstance().level.getEntity(Integer.parseInt(entry.key().substring(WheelService.PET_PREFIX.length())));
            var label = Component.literal(entry.label() + " ").append(pet == null ? Component.literal("?") : pet.getDisplayName());
            return new Slot(entry.key(), "", label, new ItemStack(Items.NAME_TAG), Component.translatable("wheel.mcyukkuri.hint.rollcall"), false);
        }
        // An item whose action follows the pet's state (CareWheel.actsAs: 滚动 on a pet already laid out) reads as the action
        // the click runs now, on the same key and icon; a contextual label the design names (原谅它（摸摸）...) says in its tip which action it is.
        String acts = entry.label();
        String labelKey = acts.isEmpty() ? CareWheel.labelKey(mode, entry.key()) : acts;
        var help = Component.translatable("operation.mcyukkuri.help." + (acts.isEmpty() ? entry.key() : acts));
        Component tip = !entry.enabled()
                ? Component.translatable("wheel.mcyukkuri.greyed", Component.translatable("operation.mcyukkuri.refuse." + entry.reason()))
                : entry.running() ? Component.translatable("wheel.mcyukkuri.running", Minecraft.getInstance().options.keyUse.getTranslatedKeyMessage())
                : !acts.isEmpty() || labelKey.equals(entry.key()) ? help
                : Component.translatable("wheel.mcyukkuri.tip.base", Component.translatable("wheel.mcyukkuri.label." + entry.key()), help);
        return new Slot(entry.key(), entry.reason(), Component.translatable("wheel.mcyukkuri.label." + labelKey), icon(entry.key()), tip, entry.running());
    }

    // pointer and release

    /** Design units to GUI pixels: the wheel's size follows the window height. */
    private static double scale() {
        return Mth.clamp(Minecraft.getInstance().getWindow().getGuiScaledHeight() * 0.34 / WheelGeometry.OUTER_TO, 0.55, 1.7);
    }

    /** Moves the pointer by the mouse travel since last looked (the cursor is grabbed, so its position runs on without bounds). */
    private void movePointer() {
        var mc = Minecraft.getInstance();
        var mouse = mc.mouseHandler;
        double dx = mouse.xpos() - lastMouseX, dy = mouse.ypos() - lastMouseY;
        lastMouseX = mouse.xpos();
        lastMouseY = mouse.ypos();
        if (!mouse.isMouseGrabbed() || mc.getWindow().getScreenWidth() == 0) return;
        double toDesign = GAIN * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth() / scale();
        px += dx * toDesign;
        py += dy * toDesign;
        double length = Math.hypot(px, py), max = WheelGeometry.OUTER_TO - 1;
        if (length > max) {
            px *= max / length;
            py *= max / length;
        }
        refreshHit();
    }

    private void refreshHit() {
        boolean twoRings = !awaiting() && mode.categories;
        hit = WheelGeometry.hit(px, py, sizes, open, twoRings);
        double r = Math.hypot(px, py);
        if (twoRings && hit.kind() == WheelGeometry.Kind.NONE && sizes.length > 0 && r > WheelGeometry.INNER_TO) {
            // A quick flick can carry the pointer past the inner ring within one frame: off the open fan, its direction picks the category.
            double k = (WheelGeometry.INNER_FROM + WheelGeometry.INNER_TO) / 2 / r;
            open = WheelGeometry.hit(px * k, py * k, sizes, -1, true).group();
            hit = WheelGeometry.hit(px, py, sizes, open, true);
        }
        if (hit.kind() == WheelGeometry.Kind.GROUP) open = hit.group();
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
        double s = scale();
        int w = g.guiWidth(), h = g.guiHeight();
        Component caption = Component.translatable("wheel.mcyukkuri.hint." + (awaiting() ? "wait" : "hold")), sub = null;
        ItemStack centreIcon = null;
        g.pose().pushPose();
        g.pose().translate(w / 2.0, h / 2.0, 0);
        g.pose().scale((float) s, (float) s, 1);
        if (awaiting()) {
            for (int i = 0; i < 6; i++) {
                double mid = WheelGeometry.sectorMid(i, 6);
                sector(g, WheelGeometry.INNER_FROM, WheelGeometry.INNER_TO, mid - 30 + GAP, mid + 30 - GAP, FILL_GHOST);
            }
        }
        int count = sectors.size();
        for (int i = 0; i < count; i++) {
            var sector = sectors.get(i);
            double mid = WheelGeometry.sectorMid(i, count), half = 180.0 / count - GAP;
            if (mode.categories) {
                boolean opened = open == i, here = hit.kind() == WheelGeometry.Kind.GROUP && hit.group() == i;
                sector(g, WheelGeometry.INNER_FROM, WheelGeometry.INNER_TO, mid - half, mid + half,
                        opened || here ? FILL_OPEN : DANGER.contains(sector.key()) ? FILL_DANGER : FILL);
                if (sector.slots().stream().anyMatch(Slot::running))
                    sector(g, WheelGeometry.INNER_FROM, WheelGeometry.INNER_FROM + 3, mid - half, mid + half, WheelPalette.FILL_RUNNING);
                badge(g, font, sector.label(), sector.icon(), (WheelGeometry.INNER_FROM + WheelGeometry.INNER_TO) / 2, mid, .85f, .66f, true,
                        opened ? 0xffffe6aa : TEXT);
                if (here) sub = Component.translatable("wheel.mcyukkuri.hint.group");
                if (!opened) continue;
                int entries = sector.slots().size();
                for (int j = 0; j < entries; j++) {
                    var slot = sector.slots().get(j);
                    double em = WheelGeometry.fanMid(mid, entries, j), eh = WheelGeometry.fanStep(entries) / 2 - GAP;
                    boolean over = hit.kind() == WheelGeometry.Kind.ENTRY && hit.group() == i && hit.entry() == j;
                    sector(g, WheelGeometry.OUTER_FROM, WheelGeometry.OUTER_TO, em - eh, em + eh, slotFill(slot, over, false));
                    badge(g, font, slot.label(), slot.icon(), (WheelGeometry.OUTER_FROM + WheelGeometry.OUTER_TO) / 2, em, .85f, .64f, slot.enabled(),
                            !slot.enabled() ? TEXT_GREY : over ? TEXT_HOVER : TEXT);
                    if (over) {
                        caption = slot.label();
                        sub = slot.tip();
                        centreIcon = slot.icon();
                    }
                }
            } else {
                var slot = sector.slots().get(0);
                boolean over = hit.kind() == WheelGeometry.Kind.ENTRY && hit.group() == i;
                sector(g, WheelGeometry.INNER_FROM, WheelGeometry.OUTER_TO, mid - half, mid + half, slotFill(slot, over, true));
                badge(g, font, slot.label(), slot.icon(), (WheelGeometry.INNER_FROM + WheelGeometry.OUTER_TO) / 2, mid, 1f, .72f, slot.enabled(),
                        !slot.enabled() ? TEXT_GREY : over ? TEXT_HOVER : TEXT);
                if (over) {
                    caption = slot.label();
                    sub = slot.tip();
                    centreIcon = slot.icon();
                }
            }
        }
        sector(g, 0, WheelGeometry.DEAD, 0, 360, FILL_DEAD);
        if (centreIcon != null) icon(g, centreIcon, 0, 0, 1.2f, true);
        if (!awaiting()) {
            line(g, px, py);
            sector(g, 0, 2.6, 0, 360, LINE, px, py);
        }
        g.pose().popPose();
        // Text is drawn at the window's own scale so it stays readable when the wheel is small.
        int top = (int) (h / 2.0 - WheelGeometry.OUTER_TO * s - 14), bottom = (int) (h / 2.0 + WheelGeometry.OUTER_TO * s + 8);
        g.drawCenteredString(font, awaiting() ? target : Component.translatable("wheel.mcyukkuri.mode." + mode.name().toLowerCase(Locale.ROOT), target),
                w / 2, top, NAME);
        panel(g, font, caption, sub, w / 2, bottom);
    }

    private static void panel(GuiGraphics g, Font font, Component caption, Component sub, int cx, int top) {
        List<FormattedCharSequence> lines = sub == null ? List.of() : font.split(sub, 240);
        int width = font.width(caption);
        for (var line : lines) width = Math.max(width, font.width(line));
        g.fill(cx - width / 2 - 5, top - 2, cx + width / 2 + 5, top + 10 + lines.size() * 10, 0x80000000);
        g.drawCenteredString(font, caption, cx, top, 0xffffffff);
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), cx - font.width(lines.get(i)) / 2, top + 11 + i * 10, CAPTION, false);
    }

    private static int slotFill(Slot slot, boolean over, boolean plain) {
        if (!slot.enabled()) return FILL_GREY;
        boolean danger = DANGER.contains(slot.key());
        if (over) return danger ? FILL_DANGER_HOVER : FILL_HOVER;
        if (slot.running()) return WheelPalette.FILL_RUNNING;
        if (plain && (slot.key().equals("release") || slot.key().equals("lift"))) return FILL_ACCENT;
        return danger ? FILL_DANGER : FILL;
    }

    /** An item icon over a small label, centred on a point of the ring. */
    private static void badge(GuiGraphics g, Font font, Component label, ItemStack icon, double radius, double degrees, float iconScale,
            float textScale, boolean live, int color) {
        double rad = Math.toRadians(degrees), x = radius * Math.cos(rad), y = radius * Math.sin(rad);
        icon(g, icon, x, y - 5, iconScale, live);
        g.pose().pushPose();
        g.pose().translate(x, y + 8, 0);
        g.pose().scale(textScale, textScale, 1);
        g.drawString(font, label, -font.width(label) / 2, -4, color, false);
        g.pose().popPose();
    }

    private static void icon(GuiGraphics g, ItemStack stack, double x, double y, float scale, boolean live) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        if (!live) RenderSystem.setShaderColor(.45f, .45f, .45f, 1); // item render types are mostly opaque: darken rather than fade
        g.renderItem(stack, -8, -8);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        g.pose().popPose();
    }

    private static void sector(GuiGraphics g, double from, double to, double a0, double a1, int color) {
        sector(g, from, to, a0, a1, color, 0, 0);
    }

    /** A filled ring sector around (cx, cy), degrees clockwise from the right; radius 0 makes a pie slice or, over 360 degrees, a disc. */
    private static void sector(GuiGraphics g, double from, double to, double a0, double a1, int color, double cx, double cy) {
        int steps = Math.max(2, (int) Math.ceil((a1 - a0) / 4));
        var pose = g.pose().last().pose();
        beginFill();
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= steps; i++) {
            double rad = Math.toRadians(a0 + (a1 - a0) * i / steps);
            double cos = Math.cos(rad), sin = Math.sin(rad);
            buffer.addVertex(pose, (float) (cx + to * cos), (float) (cy + to * sin), 0).setColor(color);
            buffer.addVertex(pose, (float) (cx + from * cos), (float) (cy + from * sin), 0).setColor(color);
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        endFill();
    }

    /** The pointer line from the centre to the pointer. */
    private static void line(GuiGraphics g, double x, double y) {
        double length = Math.hypot(x, y);
        if (length < 1) return;
        double nx = -y / length * 1.1, ny = x / length * 1.1;
        var pose = g.pose().last().pose();
        beginFill();
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        buffer.addVertex(pose, (float) nx, (float) ny, 0).setColor(LINE);
        buffer.addVertex(pose, (float) -nx, (float) -ny, 0).setColor(LINE);
        buffer.addVertex(pose, (float) (x + nx), (float) (y + ny), 0).setColor(LINE);
        buffer.addVertex(pose, (float) (x - nx), (float) (y - ny), 0).setColor(LINE);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        endFill();
    }

    private static void beginFill() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
    }

    private static void endFill() {
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }
}
