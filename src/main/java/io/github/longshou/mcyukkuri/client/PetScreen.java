package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.interaction.CareLineage;
import io.github.longshou.mcyukkuri.interaction.PetMenu;
import io.github.longshou.mcyukkuri.interaction.PetMenu.Field;
import io.github.longshou.mcyukkuri.interaction.PetMenu.Page;
import io.github.longshou.mcyukkuri.life.NeedWarnings;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.PetLessons;
import io.github.longshou.mcyukkuri.pet.PetWords;
import io.github.longshou.mcyukkuri.pet.SpoilSteps;
import io.github.longshou.mcyukkuri.pet.exam.ExamItem;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.opengl.GL11;

/**
 * The pet window in the care wheel's palette: the live model on the left on every page (turned by dragging), and one of four pages on the
 * right — how it is, its skills, the house rules and its family. Nothing is cut short: text wraps, and a page that is taller than the
 * window scrolls inside it.
 */
public final class PetScreen extends AbstractContainerScreen<PetMenu> {
    private static final int PAD = 6, GAP = 4, TAB_HEIGHT = 16, FOOT_HEIGHT = 16, LINE = 10, ROW = 17, BUTTON = 14;
    private static final int TWO_COLUMNS = 230, INSET = 5;
    private static final String KEY = "window.mcyukkuri.";

    /** One piece of the page, drawn where the page's top left corner has scrolled to. */
    private interface Painter { void paint(GuiGraphics g, int x, int y); }

    /** A button of the page and how far down the page it sits. */
    private record Placed(AbstractWidget widget, int y) {}

    private final ModelPreview model = new ModelPreview();
    private final List<Painter> painters = new ArrayList<>();
    private final List<Placed> placed = new ArrayList<>();
    private Page page;
    /** What the window was laid out from; any change lays it out again. */
    private int[] shown;
    private int sideWidth, bodyY, bodyHeight, viewX, viewY, viewWidth, viewHeight, contentHeight, scroll;
    private boolean givingUp;

    public PetScreen(PetMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        page = menu.start();
    }

    /** For the recorder and the capture: the page shown, and turning to another as a click on its tab does. */
    public Page page() { return page; }

    public void turnTo(Page target) {
        if (target == page) return;
        page = target;
        scroll = 0;
        givingUp = false;
        build();
    }

    @Override protected void init() {
        imageWidth = Math.min(440, width - 8);
        imageHeight = Math.min(290, height - 8);
        super.init();
        build();
    }

    @Override protected void containerTick() {
        super.containerTick();
        if (!Arrays.equals(shown, signature())) build();
    }

    private int value(Field field) { return menu.value(field); }

    private boolean own() { return value(Field.OWNED) == 1; }

    private int[] signature() {
        var pet = menu.subject();
        int fields = Field.values().length, skills = Ability.values().length;
        int[] now = new int[fields + skills + 3];
        for (var field : Field.values()) now[field.ordinal()] = value(field);
        for (var skill : Ability.values()) now[fields + skill.ordinal()] = menu.points(skill);
        if (pet != null) {
            now[fields + skills] = Mth.ceil(pet.getHealth());
            now[fields + skills + 1] = pregnant(pet) ? 1 : 0;
            now[fields + skills + 2] = pet.getDisplayName().getString().hashCode();
        }
        return now;
    }

    private static boolean pregnant(YukkuriEntity pet) { return pet.liveChildCount() > Integer.bitCount(pet.liveBornMask()); }

    private boolean has(Page target) {
        return switch (target) {
            case STATUS, FAMILY -> true;
            case SKILLS -> own() || menu.start() == Page.SKILLS;
            case RULES -> value(Field.OBEDIENCE) > 0;
        };
    }

    private static Component word(String key, Object... args) { return Component.translatable(KEY + key, args); }

    // layout

    private void build() {
        int focus = -1;
        for (int i = 0; i < placed.size(); i++) if (placed.get(i).widget() == getFocused()) focus = i;
        setFocused(null);
        clearWidgets();
        painters.clear();
        placed.clear();
        shown = signature();
        // The server's first word may still be on its way; a page is only given up once it is known not to be there.
        if (value(Field.ENTITY_LOW) != 0 && !has(page)) page = Page.STATUS;

        sideWidth = Mth.clamp(imageWidth * 3 / 10, 92, 132);
        bodyY = topPos + PAD + TAB_HEIGHT + GAP;
        bodyHeight = imageHeight - 2 * PAD - TAB_HEIGHT - 2 * GAP - FOOT_HEIGHT;
        viewX = leftPos + PAD + sideWidth + GAP + INSET;
        viewWidth = imageWidth - 2 * PAD - sideWidth - GAP - 2 * INSET - 3;
        viewY = bodyY + INSET;
        viewHeight = bodyHeight - 2 * INSET;

        var pages = Arrays.stream(Page.values()).filter(this::has).toList();
        int tabWidth = (imageWidth - 2 * PAD - (pages.size() - 1) * GAP) / pages.size();
        for (int i = 0; i < pages.size(); i++) {
            var target = pages.get(i);
            var tab = addRenderableWidget(new WheelPalette.Tab(leftPos + PAD + i * (tabWidth + GAP), topPos + PAD, tabWidth, TAB_HEIGHT,
                    word("tab." + CareLineage.id(target)), button -> turnTo(target)));
            tab.active = target != page;
        }
        footer();
        contentHeight = switch (page) {
            case STATUS -> status();
            case SKILLS -> skills();
            case RULES -> rules();
            case FAMILY -> family();
        };
        place();
        if (focus >= 0 && focus < placed.size()) super.setFocused(placed.get(focus).widget());
    }

    private void footer() {
        int y = topPos + imageHeight - PAD - FOOT_HEIGHT, room = Math.min(104, (imageWidth - 2 * PAD - 2 * GAP) / 3);
        int right = leftPos + imageWidth - PAD - room;
        // Another of the owner's own pets within reach.
        if (value(Field.PETS_NEAR) > (own() ? 1 : 0))
            footButton(word("next_pet"), leftPos + PAD, y, room, null, () -> click(PetMenu.NEXT_PET_BUTTON + page.ordinal()));
        footButton(Component.translatable("gui.done"), leftPos + (imageWidth - room) / 2, y, room, null, this::onClose);
        if (page == Page.STATUS && value(Field.OBEDIENCE) > 0 && !menu.readonly()) {
            // The first click only asks, the second gives the pet up.
            var give = footButton(Component.translatable(givingUp ? "care.mcyukkuri.abandon.sure" : "care.mcyukkuri.abandon"), right, y, room,
                    Component.translatable("operation.mcyukkuri.help.abandon"), () -> {
                        if (givingUp) click(PetMenu.ABANDON_BUTTON);
                        givingUp = !givingUp;
                        build();
                    });
            give.danger = true;
            give.armed = givingUp;
        }
        if (page == Page.RULES && !menu.readonly())
            footButton(Component.translatable("rules.mcyukkuri.sync_nearby"), right, y, room,
                    Component.translatable("rules.mcyukkuri.sync_nearby.help"), () -> click(PetMenu.RULE_SYNC_BUTTON));
    }

    private WheelPalette.Flat footButton(Component label, int x, int y, int w, Component tip, Runnable press) {
        var button = Button.builder(label, b -> press.run()).bounds(x, y, w, FOOT_HEIGHT);
        if (tip != null) button.tooltip(Tooltip.create(tip));
        return addRenderableWidget((WheelPalette.Flat) button.build(WheelPalette.Flat::new));
    }

    private void click(int id) {
        if (minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    /** A button of the page, at (x, y) in the page's own coordinates; it takes clicks only where the page shows. */
    private void pageButton(Component label, int x, int y, int w, int h, Component tip, boolean active, Runnable press) {
        var builder = Button.builder(label, b -> press.run()).bounds(viewX + x, viewY + y, w, h);
        if (tip != null) builder.tooltip(Tooltip.create(tip));
        var button = (WheelPalette.Flat) builder.build(WheelPalette.Flat::new);
        button.clip = this::inView;
        button.active = active;
        placed.add(new Placed(addWidget(button), y));
    }

    private void place() {
        scroll = Mth.clamp(scroll, 0, Math.max(0, contentHeight - viewHeight));
        for (var entry : placed) {
            var widget = entry.widget();
            widget.setY(viewY + entry.y() - scroll);
            widget.visible = entry.y() + widget.getHeight() > scroll && entry.y() < scroll + viewHeight;
        }
    }

    private boolean inView(double x, double y) { return x >= viewX && x < viewX + viewWidth && y >= viewY && y < viewY + viewHeight; }

    /** Wrapped text on the page; returns the height it takes. */
    private int text(Component text, int x, int y, int w, int color) {
        var lines = font.split(text, Math.max(16, w));
        painters.add((g, left, top) -> {
            for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), left + x, top + y + i * LINE, color, false);
        });
        return lines.size() * LINE;
    }

    private int heading(Component text, int x, int y, int w) {
        int height = text(text, x, y, w, WheelPalette.NAME);
        painters.add((g, left, top) -> WheelPalette.divider(g, left + x, top + y + height, w));
        return height + 4;
    }

    // how it is

    /** A named value; one that takes the whole row stands on its own line. */
    private record Cell(String name, Component value, boolean wide) {}

    private int status() {
        var pet = menu.subject();
        if (pet == null) return text(Component.translatable("care.mcyukkuri.unavailable"), 0, 0, viewWidth, WheelPalette.TEXT_GREY);
        var cells = new ArrayList<Cell>();
        if (own()) {
            var closeness = PetWords.closeness(value(Field.CLOSENESS));
            // Under its field's name the middle step is just 一般; the lines where a band stands alone say of what.
            cells.add(new Cell("closeness", closeness.endsWith(".plain") ? word("closeness.plain") : Component.translatable(closeness), false));
            cells.add(new Cell("fear", Component.translatable(PetWords.dread(value(Field.DREAD) / 100.0)), false));
            if (value(Field.OBEDIENCE) > 0) cells.add(new Cell("obedience", Component.translatable("rules.mcyukkuri.obedience." + value(Field.OBEDIENCE)), false));
            cells.add(new Cell("mood", word("mood." + value(Field.MOOD)), false));
            cells.add(new Cell("needs", needs(), true));
        }
        cells.add(new Cell("health", Component.translatable(PetWords.health(pet.getHealth(), pet.getMaxHealth())), false));
        cells.add(new Cell("pregnancy", word(pregnant(pet) ? "pregnancy.yes" : "none"), false));
        if (own()) {
            cells.add(new Cell("intelligence", Component.translatable(PetWords.intelligence(value(Field.INTELLIGENCE))), false));
            cells.add(new Cell("stress", Component.translatable(PetWords.stress(value(Field.STRESS))), false));
            cells.add(new Cell("neglect", Component.translatable(PetWords.neglect(value(Field.NEGLECT))), false));
        }
        cells.add(new Cell("identity", Component.translatable(pet.identityTranslationKey()), false));
        var lineage = menu.lineage();
        if (lineage != null && !lineage.roleKey().isEmpty()) cells.add(new Cell("role", Component.translatable(lineage.roleKey()), false));
        if (value(Field.TITLE) > 0) cells.add(new Cell("title", Component.translatable("title.mcyukkuri.pet." + value(Field.TITLE)), false));
        int grade = value(Field.GRADE);
        MutableComponent badge = Component.translatable("badge.mcyukkuri.profile.grade." + grade);
        if (grade > 0) badge.append(" · ").append(Component.translatable("badge.mcyukkuri.wear." + value(Field.WORN)));
        cells.add(new Cell("badge", badge, true));
        if (grade > 0) {
            var source = Component.translatable("badge.mcyukkuri.profile.source." + value(Field.SOURCE));
            int serial = value(Field.SERIAL) & 0xffff;
            if (serial != 0) source.append(String.format(" · No.%04X", serial));
            cells.add(new Cell("source", source, true));
        }
        cells.add(new Cell("exam", value(Field.LAST_OUTCOME) == 0 ? word("none")
                : Component.translatable("badge.mcyukkuri.profile.outcome." + (value(Field.LAST_OUTCOME) - 1))
                        .append(" · ").append(Component.translatable("badge.mcyukkuri.profile.grade." + value(Field.LAST_GRADE))), true));
        if (value(Field.OWNER_STATE) > 0) cells.add(new Cell("custody", Component.translatable("badge.mcyukkuri.profile.owner_state." + value(Field.OWNER_STATE)), true));

        int columns = viewWidth >= TWO_COLUMNS ? 2 : 1, cellWidth = (viewWidth - (columns - 1) * 8) / columns;
        int y = 0, column = 0, rowHeight = 0;
        for (var cell : cells) {
            if (cell.wide() && column > 0) {
                y += rowHeight;
                column = 0;
                rowHeight = 0;
            }
            rowHeight = Math.max(rowHeight, cell(cell, column * (cellWidth + 8), y, cell.wide() ? viewWidth : cellWidth));
            column = cell.wide() ? columns : column + 1;
            if (column >= columns) {
                y += rowHeight;
                column = 0;
                rowHeight = 0;
            }
        }
        y += rowHeight;
        if (pet.hasUnbornStem()) y += text(Component.translatable("care.mcyukkuri.stem"), 0, y + 2, viewWidth, WheelPalette.TEXT) + 2;
        return y;
    }

    private int cell(Cell cell, int x, int y, int w) {
        var name = word("field." + cell.name());
        int nameWidth = font.width(name) + 8;
        text(name, x, y, w, WheelPalette.TEXT_GREY);
        if (nameWidth + font.width(cell.value()) <= w) return text(cell.value(), x + nameWidth, y, w - nameWidth, WheelPalette.TEXT) + 3;
        return LINE + text(cell.value(), x + 8, y + LINE, w - 8, WheelPalette.TEXT) + 3;
    }

    private Component needs() {
        var all = Component.empty();
        int strongest = value(Field.STRONGEST), worst = strongest % PetMenu.BADLY - 1;
        for (var need : NeedWarnings.Need.values()) {
            if ((value(Field.NEEDS) & need.bit()) == 0) continue;
            if (!all.getSiblings().isEmpty()) all.append(word("list"));
            all.append(Component.translatable(need.ordinal() == worst ? PetWords.need(need, strongest >= PetMenu.BADLY ? 1 : 0) : PetWords.need(need)));
        }
        return all.getSiblings().isEmpty() ? word("none") : all;
    }

    // skills

    private int skills() {
        boolean own = own(), teaching = own && !menu.readonly();
        int y = 0;
        if (own) y += text(lessonState(), 0, y, viewWidth, WheelPalette.CAPTION) + 3;
        var domestic = Arrays.stream(Ability.values()).filter(skill -> skill.domestic).toList();
        int nameWidth = domestic.stream().mapToInt(skill -> font.width(Component.translatable(skill.translationKey()))).max().orElse(0);
        int wordWidth = 0;
        for (int grade = 0; grade < 4; grade++) wordWidth = Math.max(wordWidth, font.width(Component.translatable("pet.mcyukkuri.skill.grade." + grade)));
        int pips = nameWidth + 8, level = pips + 30, action = level + wordWidth + 6;
        for (var skill : domestic) {
            int top = y, grade = SkillMath.grade(menu.points(skill), skill.graded);
            text(Component.translatable(skill.translationKey()), 0, top + 4, nameWidth + 2, WheelPalette.TEXT);
            painters.add((g, left, upper) -> {
                for (int i = 0; i < 3; i++)
                    g.fill(left + pips + i * 9, upper + top + 5, left + pips + i * 9 + 7, upper + top + 11, i < grade ? WheelPalette.MARK : WheelPalette.PIP_OFF);
            });
            text(Component.translatable("pet.mcyukkuri.skill.grade." + grade), level, top + 4, wordWidth + 2,
                    grade == 0 ? WheelPalette.TEXT_GREY : WheelPalette.TEXT);
            y += ROW;
            if (!teaching) continue;
            int lesson = PetMenu.LESSONS.indexOf(skill);
            Component missing = missing(skill, lesson);
            if (missing == null) {
                var label = word("teach");
                int w = Math.min(viewWidth - action, font.width(label) + 14);
                // A lesson whose button finds no room beside the level stands under it.
                boolean beside = w >= font.width(label) + 6;
                if (!beside) w = font.width(label) + 14;
                boolean free = value(Field.BUSY) == 0 && value(Field.LESSON_STATE) == 0 && value(Field.READY) == 1;
                pageButton(label, beside ? viewWidth - w : 8, beside ? top + 1 : y, w, BUTTON, word("lesson." + skill.key()), free,
                        () -> click(PetMenu.LESSON_BUTTON + lesson));
                if (!beside) y += ROW;
            } else if (font.width(missing) <= viewWidth - action) {
                text(missing, viewWidth - font.width(missing), top + 4, font.width(missing) + 2, WheelPalette.TEXT_GREY);
            } else {
                y += text(missing, 8, y - 2, viewWidth - 8, WheelPalette.TEXT_GREY) + 1;
            }
        }
        if (!own) return y;
        y += 4;
        if (value(Field.PREDATOR) == 1) y = orders(y);
        else y = nextBadge(y);
        if (teaching && value(Field.GRADE) > 0) {
            boolean idle = value(Field.BUSY) == 0;
            int w = (viewWidth - GAP) / 2;
            pageButton(word("detach"), 0, y + 3, w, BUTTON + 2, word("detach.tip"), idle && value(Field.WORN) == 1, () -> click(PetMenu.DETACH_BUTTON));
            pageButton(word("attach"), w + GAP, y + 3, w, BUTTON + 2, word("attach.tip"),
                    idle && value(Field.WORN) == 0 && value(Field.ACCESSORY) == 1, () -> click(PetMenu.ATTACH_BUTTON));
            y += BUTTON + 7;
        }
        return y;
    }

    /** What stands in the way of teaching this skill by a button, null when a lesson's button belongs here. */
    private Component missing(Ability skill, int lesson) {
        if (lesson >= 0) return (value(Field.LESSON_MASK) >> skill.ordinal() & 1) == 1 || value(Field.READY) == 0 ? null : word("need." + skill.key());
        if (skill == Ability.READ_HAND) return word("need.read_hand");
        return word(SkillMath.grade(menu.points(Ability.READ_HAND), true) == 0 ? "need.tidying_first" : "need.tidying");
    }

    private Component lessonState() {
        int state = value(Field.LESSON_STATE), obstacle = value(Field.OBSTACLE);
        // Greyed lesson buttons need their reason in words: the same gate the server holds a lesson to.
        String blocked = value(Field.BUSY) == 1 ? "busy" : value(Field.NEAR) == 0 ? "far"
                : obstacle > 0 ? PetLessons.Obstacle.values()[obstacle - 1].key() : null;
        MutableComponent line = state == PetMenu.AWAITING_FEEDBACK ? Component.empty().append(word("state.awaiting"))
                : state > 0 ? Component.empty().append(word("state.running", Component.translatable(Ability.values()[state - 1].translationKey())))
                : Component.empty().append(blocked == null ? word("state.idle") : word("state.unready", word("unready." + blocked)));
        if (value(Field.TODAY) > 0) line.append(" · ").append(word("today", value(Field.TODAY)));
        if (value(Field.COOLDOWN) > 0) line.append(" · ").append(word("rest", value(Field.COOLDOWN)));
        return line;
    }

    private int nextBadge(int y) {
        int grade = value(Field.GRADE);
        if (grade >= BadgeGrade.GOLD.id()) return y + heading(word("next.top"), 0, y, viewWidth);
        var target = BadgeGrade.of(grade).higher();
        y += heading(word("next", Component.translatable("badge.mcyukkuri.profile.grade." + target.id())), 0, y, viewWidth);
        var items = ExamItem.of(target);
        var labels = new ArrayList<Component>();
        int widest = 0;
        for (int i = 0; i < items.size(); i++) {
            var label = Component.translatable("exam.mcyukkuri.item." + items.get(i).key()).append("　")
                    .append(word("ready." + ExamItem.unpack(value(Field.READINESS), i).key()));
            labels.add(label);
            widest = Math.max(widest, font.width(label) + 12);
        }
        int columns = Mth.clamp(viewWidth / widest, 1, 3), cell = viewWidth / columns;
        for (int i = 0; i < items.size(); i++) {
            int x = i % columns * cell, top = y + i / columns * 12;
            int color = switch (ExamItem.unpack(value(Field.READINESS), i)) {
                case READY -> WheelPalette.GOOD;
                case SHAKY -> WheelPalette.MARK;
                case NO -> WheelPalette.BAD;
            };
            painters.add((g, left, upper) -> g.fill(left + x + 1, upper + top + 2, left + x + 6, upper + top + 7, color));
            text(labels.get(i), x + 10, top, viewWidth - x - 10, WheelPalette.TEXT);
        }
        y += (items.size() + columns - 1) / columns * 12 + 2;
        ExamItem weakest = null;
        for (var wanted : new ExamItem.Readiness[]{ExamItem.Readiness.NO, ExamItem.Readiness.SHAKY}) {
            for (int i = 0; weakest == null && i < items.size(); i++)
                if (ExamItem.unpack(value(Field.READINESS), i) == wanted) weakest = items.get(i);
        }
        return y + text(word(weakest == null ? "advice.ready" : "advice." + weakest.key()), 0, y, viewWidth, WheelPalette.CAPTION);
    }

    private int orders(int y) {
        y += heading(Component.translatable("predator.mcyukkuri.control_state",
                Component.translatable("predator.mcyukkuri.order." + value(Field.ORDER)),
                Component.translatable("predator.mcyukkuri.obedient." + value(Field.OBEDIENT))), 0, y, viewWidth);
        int count = PetMenu.ORDER_RETURN_BUTTON - PetMenu.ORDER_PEACEFUL_BUTTON + 1, w = (viewWidth - (count - 1) * GAP) / count;
        boolean active = !menu.readonly() && value(Field.BUSY) == 0 && value(Field.OBEDIENT) == 1;
        for (int i = 0; i < count; i++) {
            int id = PetMenu.ORDER_PEACEFUL_BUTTON + i;
            pageButton(Component.translatable("badge.mcyukkuri.action." + id), i * (w + GAP), y, w, BUTTON + 2,
                    Component.translatable("badge.mcyukkuri.help." + id), active, () -> click(id));
        }
        return y + BUTTON + 4;
    }

    // house rules

    private int rules() {
        var head = Component.empty().append(Component.translatable(value(Field.TOLD) == 1 ? "rules.mcyukkuri.told" : "rules.mcyukkuri.untold"));
        int obedience = value(Field.OBEDIENCE);
        head.append(" · ").append(obedience == 2 ? word("obedience.average") : Component.translatable("rules.mcyukkuri.obedience." + obedience));
        int spoil = value(Field.SPOIL);
        if (spoil > 0 && spoil < SpoilSteps.Step.values().length) {
            var key = SpoilSteps.statusKey(SpoilSteps.Step.values()[spoil]);
            if (!key.isEmpty()) head.append(" · ").append(Component.translatable(key));
        }
        if (menu.readonly()) head.append(" · ").append(Component.translatable("rules.mcyukkuri.readonly"));
        int y = text(head, 0, 0, viewWidth, WheelPalette.CAPTION) + 4;
        int columns = viewWidth >= TWO_COLUMNS ? 2 : 1, w = (viewWidth - (columns - 1) * GAP) / columns;
        int column = 0, rowHeight = 0;
        for (var rule : HouseRule.values()) {
            boolean on = (value(Field.RULES) & rule.bit()) != 0;
            var label = Component.translatable(on ? "options.on.composed" : "options.off.composed",
                    Component.translatable("rules.mcyukkuri." + rule.key()));
            int h = Math.max(BUTTON + 2, font.split(label, w - 12).size() * LINE + 6);
            var toggle = new WheelPalette.RuleToggle(viewX + column * (w + GAP), viewY + y, w, h, label, on,
                    b -> click(PetMenu.RULE_BUTTON + rule.ordinal()));
            toggle.clip = this::inView;
            toggle.active = !menu.readonly(); // read from afar: the rules are shown, never changed
            placed.add(new Placed(addWidget(toggle), y));
            rowHeight = Math.max(rowHeight, h + 2);
            if (++column == columns) {
                column = 0;
                y += rowHeight;
                rowHeight = 0;
            }
        }
        return y + rowHeight;
    }

    // family

    private record Line(Component text, boolean heading) {}

    private int family() {
        var ancestors = new ArrayList<Line>();
        var relations = new ArrayList<Line>();
        var lineage = menu.lineage();
        for (var relation : CareLineage.Relation.values()) {
            if (relation == CareLineage.Relation.LEADER && !lineage.groupKey().isEmpty()) {
                relations.add(new Line(Component.translatable("care.mcyukkuri.group"), true));
                relations.add(new Line(Component.translatable(lineage.groupKey()), false));
            }
            var side = switch (relation) {
                case MOTHER, FATHER, SOURCE, SIBLINGS, FOSTER_PARENT -> ancestors;
                case MATE, CHILDREN, LEADER -> relations;
            };
            boolean headed = false;
            for (var entry : lineage.entries()) {
                if (entry.relation() != relation) continue;
                if (!headed) {
                    side.add(new Line(Component.translatable("care.mcyukkuri.relation." + CareLineage.id(relation)), true));
                    headed = true;
                }
                side.add(new Line(entry.label(), false));
            }
        }
        if (ancestors.isEmpty() && relations.isEmpty()) ancestors.add(new Line(Component.translatable("care.mcyukkuri.no_relations"), false));
        int height;
        if (viewWidth >= TWO_COLUMNS && !ancestors.isEmpty() && !relations.isEmpty()) {
            int w = (viewWidth - 8) / 2;
            height = Math.max(column(ancestors, 0, 0, w), column(relations, w + 8, 0, w));
        } else {
            height = column(ancestors, 0, 0, viewWidth);
            height = column(relations, 0, height, viewWidth);
        }
        height += 4;
        return height + text(word("parents", parentBadge(value(Field.MOTHER_BADGE)), parentBadge(value(Field.FATHER_BADGE))),
                0, height, viewWidth, WheelPalette.CAPTION);
    }

    private static Component parentBadge(int grade) {
        return grade < 0 ? word("unknown") : Component.translatable("badge.mcyukkuri.profile.grade." + grade);
    }

    private int column(List<Line> lines, int x, int y, int w) {
        for (var line : lines) y += line.heading() ? heading(line.text(), x, y, w) : text(line.text(), x, y, w, WheelPalette.TEXT) + 1;
        return y;
    }

    // drawing

    @Override protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        WheelPalette.panel(g, leftPos, topPos, imageWidth, imageHeight);
        int sideX = leftPos + PAD, cardX = sideX + sideWidth + GAP;
        WheelPalette.card(g, sideX, bodyY, sideWidth, bodyHeight);
        WheelPalette.card(g, cardX, bodyY, leftPos + imageWidth - PAD - cardX, bodyHeight);
        side(g, sideX);
        g.enableScissor(viewX, viewY, viewX + viewWidth + 3, viewY + viewHeight);
        for (var painter : painters) painter.paint(g, viewX, viewY - scroll);
        for (var entry : placed) entry.widget().render(g, mouseX, mouseY, partial);
        g.disableScissor();
        if (contentHeight > viewHeight) {
            int thumb = Math.max(9, viewHeight * viewHeight / contentHeight);
            int top = viewY + (viewHeight - thumb) * scroll / (contentHeight - viewHeight);
            g.fill(viewX + viewWidth + 1, top, viewX + viewWidth + 3, top + thumb, WheelPalette.TEXT_GREY);
        }
    }

    /** The individual itself, with its name and a few words under it. */
    private void side(GuiGraphics g, int x) {
        var pet = menu.subject();
        var lines = new ArrayList<net.minecraft.util.FormattedCharSequence>();
        var colors = new ArrayList<Integer>();
        int w = sideWidth - 8;
        add(lines, colors, word("orbit"), w, WheelPalette.TEXT_GREY);
        if (pet != null) {
            add(lines, colors, pet.getDisplayName(), w, WheelPalette.NAME);
            if (pet.hasCustomName()) add(lines, colors, pet.getTypeName(), w, WheelPalette.TEXT);
            var lineage = menu.lineage();
            var stage = pet.lifeStage() == FamilyLife.Stage.JUVENILE.ordinal() && lineage != null && lineage.stage().equals("subadult")
                    ? Component.translatable("stage.mcyukkuri.subadult") : StatusStrip.of(pet).stage().copy();
            int grade = value(Field.GRADE);
            if (grade > 0) stage.append(" · ").append(Component.translatable("badge.mcyukkuri.profile.grade." + grade));
            add(lines, colors, stage, w, WheelPalette.TEXT);
            var state = Component.empty();
            if (own()) {
                state.append(Component.translatable(PetWords.closeness(value(Field.CLOSENESS))));
                int strongest = value(Field.STRONGEST);
                if (strongest > 0) state.append(" · ").append(Component.translatable(
                        PetWords.need(NeedWarnings.Need.values()[strongest % PetMenu.BADLY - 1], strongest >= PetMenu.BADLY ? 1 : 0)));
            } else {
                state.append(Component.translatable(pet.identityTranslationKey()));
            }
            add(lines, colors, state, w, WheelPalette.CAPTION);
        }
        int textHeight = lines.size() * LINE + 3, modelHeight = Math.max(24, bodyHeight - textHeight - 4);
        if (pet != null) {
            model.draw(g, pet, x + 3, bodyY + 3, sideWidth - 6, modelHeight - 4);
            // Keep the text in front when the model reaches beyond its box.
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }
        int y = bodyY + bodyHeight - textHeight;
        g.fill(x + 1, y - 2, x + sideWidth - 1, bodyY + bodyHeight - 1, WheelPalette.STRIP);
        for (int i = 0; i < lines.size(); i++)
            g.drawString(font, lines.get(i), x + (sideWidth - font.width(lines.get(i))) / 2, y + i * LINE, colors.get(i), false);
    }

    private void add(List<net.minecraft.util.FormattedCharSequence> lines, List<Integer> colors, Component text, int w, int color) {
        for (var line : font.split(text, w)) {
            lines.add(line);
            colors.add(color);
        }
    }

    @Override protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) { }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
    }

    // input

    private boolean overModel(double x, double y) {
        return x >= leftPos + PAD && x < leftPos + PAD + sideWidth && y >= bodyY && y < bodyY + bodyHeight;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && overModel(x, y)) {
            model.press();
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return button == 0 && model.drag(dx, dy) || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        return button == 0 && model.release() || super.mouseReleased(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical != 0 && overModel(x, y)) {
            model.zoom(vertical);
            return true;
        }
        if (vertical != 0 && inView(x, y)) {
            scroll -= (int) Math.round(vertical * ROW);
            place();
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    /** A button reached by the keyboard is scrolled into sight. */
    @Override public void setFocused(GuiEventListener listener) {
        super.setFocused(listener);
        for (var entry : placed) {
            if (entry.widget() != listener) continue;
            if (entry.y() < scroll) scroll = entry.y();
            else if (entry.y() + entry.widget().getHeight() > scroll + viewHeight) scroll = entry.y() + entry.widget().getHeight() - viewHeight;
            else return;
            place();
        }
    }
}
