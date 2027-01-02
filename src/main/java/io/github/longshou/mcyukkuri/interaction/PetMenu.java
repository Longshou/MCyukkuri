package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.life.NeedWarnings;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.PetLessons;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.pet.exam.ExamItem;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.predator.PredatorLife;
import io.github.longshou.mcyukkuri.registry.ModMenus;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import java.util.Comparator;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

/**
 * The one window of an individual: how it is, its skills, the house rules and its family. The care wheel's 档案 opens it on the first page
 * and the pet handbook on the skills; from beyond arm's reach it only reads. One window shows one individual: choosing another of the
 * owner's pets opens it again on that one. Every button is rechecked against the server's current state.
 */
public final class PetMenu extends AbstractContainerMenu {
    public enum Page { STATUS, SKILLS, RULES, FAMILY }

    /** What the server keeps telling the window. The owner's own fields (from {@link #CLOSENESS} on) stay zero for anyone else. */
    public enum Field {
        ENTITY_LOW, ENTITY_HIGH, PETS_NEAR, OWNED, NEAR, BUSY, GRADE, WORN, SOURCE, SERIAL, ACCESSORY, TITLE, OWNER_STATE, LAST_OUTCOME, LAST_GRADE,
        MOTHER_BADGE, FATHER_BADGE, PREDATOR, OBEDIENT, ORDER,
        /** The relation's closeness, -100..100. */
        CLOSENESS,
        /** Dread of the owner in percent. */
        DREAD,
        /** The obedience band 1-3 of an own pet, whose house rules the window then has; 0 for any other individual. */
        OBEDIENCE,
        /** 0 low, 1 calm, 2 cheerful. */
        MOOD,
        NEEDS,
        /** The most pressing need as ordinal+1, plus {@link #BADLY} when beyond its first warning band; 0 when none. */
        STRONGEST,
        INTELLIGENCE, STRESS, NEGLECT, LESSON_STATE, COOLDOWN, TODAY, LESSON_MASK,
        /** 1 when a lesson button may be pressed. */
        READY,
        /** What keeps a lesson from starting, as {@link PetLessons.Obstacle} ordinal+1; 0 when nothing does. */
        OBSTACLE,
        READINESS, RULES, TOLD, SPOIL
    }

    public static final int BADLY = 16;
    /** The directed lessons, in button order. */
    public static final List<Ability> LESSONS = List.of(Ability.WAIT, Ability.TOILET, Ability.FOOD_GUARD, Ability.GREETING, Ability.COUNTING);
    /** {@link Field#LESSON_STATE}: 0 idle, ability ordinal+1 while a lesson runs, this while it waits for a word. */
    public static final int AWAITING_FEEDBACK = Ability.values().length + 1;
    private static final int SKILLS_FROM = Field.values().length;

    public static final int DETACH_BUTTON = 5, ATTACH_BUTTON = 10;
    public static final int ORDER_PEACEFUL_BUTTON = 11, ORDER_RETURN_BUTTON = 13;
    private static final int ORDER_ORDINAL_OFFSET = 10;
    public static final int LESSON_BUTTON = 20;
    /** Plus the page to show: the same window on the next own pet nearby. */
    public static final int NEXT_PET_BUTTON = 30;
    public static final int RULE_BUTTON = 120;
    public static final int RULE_SYNC_BUTTON = RULE_BUTTON + HouseRule.values().length;
    /** Giving the pet up: in the window of its papers, away from everything done to it by a flick of the wheel. */
    public static final int ABANDON_BUTTON = RULE_SYNC_BUTTON + 1;
    private static final int NEAR_RANGE = 8, DAY_PARTS = 20;

    private final Player viewer;
    private final int entityId;
    private final Page start;
    private final boolean readonly;
    /** The records the client cannot see, sent when the window opens; null on the server's own container. */
    private final CareLineage lineage;
    private final ContainerData data = new SimpleContainerData(SKILLS_FROM + Ability.values().length);
    private int maskClock, mask;

    /** The server's container. */
    public PetMenu(int id, Inventory inventory, int entityId, Page start, boolean readonly) {
        this(id, inventory, entityId, start, readonly, null);
    }

    /** The client's, from the opening packet. */
    public PetMenu(int id, Inventory inventory, int entityId, Page start, boolean readonly, CareLineage lineage) {
        super(ModMenus.PET.get(), id);
        this.viewer = inventory.player;
        this.entityId = entityId;
        this.start = start;
        this.readonly = readonly;
        this.lineage = lineage;
        addDataSlots(data);
        refresh();
    }

    /** Opens the window on one individual at the page asked for. */
    public static boolean open(ServerPlayer player, YukkuriEntity subject, Page page, boolean readonly) {
        var lineage = CareLineage.of(player.serverLevel(), subject);
        var title = subject.getDisplayName();
        return player.openMenu(new MenuProvider() {
            @Override public Component getDisplayName() { return title; }
            @Override public AbstractContainerMenu createMenu(int id, Inventory inventory, Player owner) {
                return new PetMenu(id, inventory, subject.getId(), page, readonly);
            }
            /** The next pet's window takes this one's place without the mouse being recentred. */
            @Override public boolean shouldTriggerClientSideContainerClosingOnOpen() { return false; }
        }, buffer -> {
            buffer.writeVarInt(subject.getId());
            buffer.writeEnum(page);
            buffer.writeBoolean(readonly);
            lineage.write(buffer);
        }).isPresent();
    }

    public Page start() { return start; }
    public boolean readonly() { return readonly; }
    public CareLineage lineage() { return lineage; }
    public int value(Field field) { return data.get(field.ordinal()); }
    public int points(Ability skill) { return data.get(SKILLS_FROM + skill.ordinal()); }
    public int subjectId() { return entityId; }

    public YukkuriEntity subject() {
        return viewer.level().getEntity(entityId) instanceof YukkuriEntity value ? value : null;
    }

    private void set(Field field, int value) { data.set(field.ordinal(), value); }

    private List<YukkuriEntity> petsNear() {
        return viewer.level().getEntitiesOfClass(YukkuriEntity.class, viewer.getBoundingBox().inflate(NEAR_RANGE),
                        y -> y.isAlive() && y.pet().ownedBy(viewer.getUUID()) && y.pet().near(viewer)).stream()
                .sorted(Comparator.comparing(YukkuriEntity::getUUID)).toList();
    }

    private void refresh() {
        if (viewer.level().isClientSide) return;
        var subject = subject();
        if (subject == null) return;
        PetLife pet = subject.pet();
        set(Field.ENTITY_LOW, subject.getId() & 0xffff);
        set(Field.ENTITY_HIGH, subject.getId() >>> 16);
        set(Field.OWNED, pet.owned(viewer) ? 1 : 0);
        set(Field.NEAR, pet.near(viewer) ? 1 : 0);
        set(Field.BUSY, pet.busy() ? 1 : 0);
        set(Field.GRADE, pet.grade().id());
        set(Field.WORN, !pet.worn() ? 0 : subject.life().hasAccessory() ? 1 : 2);
        set(Field.SOURCE, pet.source() >= 3 ? ExamSession.CERTIFY : pet.source());
        set(Field.SERIAL, pet.serial() == null ? 0 : (int) (pet.serial().getLeastSignificantBits() & 0xffff));
        set(Field.ACCESSORY, subject.life().hasAccessory() ? 1 : 0);
        set(Field.TITLE, pet.title());
        set(Field.OWNER_STATE, pet.disqualified() ? 3 : pet.voidBadge() ? 2 : pet.abandoned() ? 1 : 0);
        var history = pet.history();
        set(Field.LAST_OUTCOME, history.isEmpty() ? 0 : history.getLast().outcome() + 1);
        set(Field.LAST_GRADE, history.isEmpty() ? 0 : history.getLast().result().id());
        var families = FamilyData.get((ServerLevel) subject.level());
        set(Field.MOTHER_BADGE, families.badgeAcquired(subject.family().mother()));
        set(Field.FATHER_BADGE, families.badgeAcquired(subject.family().father()));
        set(Field.PREDATOR, subject.profile().dangerToYukkuri() ? 1 : 0);
        set(Field.OBEDIENT, subject.predator().obedient() ? 1 : 0);
        set(Field.ORDER, subject.predator().order().ordinal());
        for (var skill : Ability.values()) data.set(SKILLS_FROM + skill.ordinal(), subject.skills().points(skill));
        if (maskClock % DAY_PARTS == 0) set(Field.PETS_NEAR, petsNear().size());
        if (pet.owned(viewer)) own(subject, pet);
        else for (int i = Field.CLOSENESS.ordinal(); i < SKILLS_FROM; i++) data.set(i, 0);
        maskClock++;
    }

    /** What only its owner may know. */
    private void own(YukkuriEntity subject, PetLife pet) {
        var personality = subject.life().personality();
        set(Field.CLOSENESS, personality.trust(viewer.getUUID()));
        set(Field.DREAD, (int) Math.round(SocialDisposition.ownerDread(subject, viewer.getUUID()) * 100));
        String mood = pet.care().mood();
        set(Field.MOOD, mood.equals("bad") ? 0 : mood.equals("ok") ? 1 : 2);
        NeedWarnings needs = subject.life().needWarnings(0);
        set(Field.NEEDS, needs.mask());
        set(Field.STRONGEST, needs.strongest() == null ? 0 : needs.strongest().ordinal() + 1 + (needs.severity() < 1 ? 0 : BADLY));
        set(Field.INTELLIGENCE, personality.intelligence());
        set(Field.STRESS, pet.stress());
        set(Field.NEGLECT, pet.neglect());
        var lessons = pet.lessons();
        set(Field.LESSON_STATE, lessons.running() ? 1 + lessons.kind().ordinal() : lessons.awaitingFeedback() ? AWAITING_FEEDBACK : 0);
        set(Field.COOLDOWN, (pet.cooldown() + 19) / 20);
        set(Field.TODAY, lessons.today());
        boolean near = pet.near(viewer);
        if (near && maskClock % DAY_PARTS == 0) {
            mask = 0;
            for (var skill : LESSONS) if (lessons.preconditionOk(viewer, skill)) mask |= 1 << skill.ordinal();
        }
        set(Field.LESSON_MASK, near ? mask : 0);
        var obstacle = lessons.obstacle(viewer);
        set(Field.OBSTACLE, obstacle == null ? 0 : obstacle.ordinal() + 1);
        set(Field.READY, near && obstacle == null && pet.cooldown() == 0 ? 1 : 0);
        set(Field.READINESS, pet.isPet() && pet.grade().id() < BadgeGrade.GOLD.id() ? ExamItem.pack(pet.grade().higher(), ExamSession.pupil(subject)) : 0);
        boolean papers = pet.isPet();
        int obedience = pet.obedience();
        set(Field.OBEDIENCE, !papers ? 0 : obedience <= 35 ? 1 : obedience >= 65 ? 3 : 2);
        set(Field.RULES, papers ? pet.conscience().ruleMask() : 0);
        set(Field.TOLD, papers && pet.conscience().told() ? 1 : 0);
        set(Field.SPOIL, papers ? pet.spoilStep().ordinal() : 0);
    }

    @Override public void broadcastChanges() {
        refresh();
        super.broadcastChanges();
    }

    @Override public boolean stillValid(Player player) {
        // A window read from afar stays open while the pet is in earshot and in sight; the near window while it is within reach.
        return player.isAlive() && !player.isSpectator()
                && InteractionDispatch.reachRefusal(player, subject(), readonly ? InteractionDispatch.VOICE_REACH : NEAR_RANGE) == null;
    }

    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (player != viewer || !(player instanceof ServerPlayer server) || !stillValid(player)) return false;
        var subject = subject();
        if (id >= NEXT_PET_BUTTON && id < NEXT_PET_BUTTON + Page.values().length) {
            var pets = petsNear();
            if (pets.isEmpty()) return false;
            int next = (pets.indexOf(subject) + 1) % pets.size();
            return open(server, pets.get(next), Page.values()[id - NEXT_PET_BUTTON], false);
        }
        if (readonly) return false;
        var pet = subject.pet();
        if (id >= RULE_BUTTON && id <= ABANDON_BUTTON) return papers(server, subject, id);
        if (!pet.near(player)) return false;
        if (id >= LESSON_BUTTON && id < LESSON_BUTTON + LESSONS.size()) {
            boolean started = pet.owned(player) && pet.lessons().start(player, LESSONS.get(id - LESSON_BUTTON));
            if (started) server.closeContainer();
            else broadcastChanges();
            return started;
        }
        boolean done = switch (id) {
            case DETACH_BUTTON -> InteractionDispatch.perform(player, subject, CareAction.REMOVE_BADGE);
            case ATTACH_BUTTON -> pet.attach(player, player.getMainHandItem());
            default -> id >= ORDER_PEACEFUL_BUTTON && id <= ORDER_RETURN_BUTTON
                    && subject.predator().command(player, PredatorLife.Order.values()[id - ORDER_ORDINAL_OFFSET]);
        };
        if (!done) player.displayClientMessage(Component.translatable("badge.mcyukkuri.unavailable"), true);
        broadcastChanges();
        return done;
    }

    /** The owner's own pet's papers: its house rules, and giving it up. */
    private boolean papers(ServerPlayer player, YukkuriEntity subject, int id) {
        var pet = subject.pet();
        if (!pet.owned(player) || !pet.isPet()) return false;
        if (id == ABANDON_BUTTON) {
            boolean gone = InteractionDispatch.perform(player, subject, CareAction.ABANDON);
            if (gone) player.closeContainer();
            return gone;
        }
        if (id == RULE_SYNC_BUTTON) {
            int synced = pet.conscience().syncNearby(player);
            player.displayClientMessage(synced > 0 ? Component.translatable("rules.mcyukkuri.synced", synced)
                    : Component.translatable("rules.mcyukkuri.synced_none"), true);
        } else {
            pet.conscience().toggle(player, HouseRule.values()[id - RULE_BUTTON]);
        }
        broadcastChanges();
        return true;
    }
}
