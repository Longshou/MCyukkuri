package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.item.CarrierContents;
import io.github.longshou.mcyukkuri.life.GlassSight;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.GlassPress;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Shop stock at its window (docs/FEATURES.md, 宠物店): a customer it perceives - a player or a resident, in the open or behind one glass
 * cell - is met the way this individual's own drives choose. The passive clock only looks through {@link Senses} and remembers what it saw;
 * the chooser weighs those read-only offers (a neighbour being sold above a customer, both below real needs and danger). Movement goes
 * through the shared {@link GoTo.Travel} path, glass contact is a {@link GlassPress}, and the clips and faces are the moment rows of the
 * reported activity. Nothing is saved: a restart only drops the moment under way.
 */
public final class ShopWindow implements MotorOwner {
    public enum Mode { APPEAL, SHOW_OFF, POLITE, PROUD, SHY, SULK, INSOLENT, NUMB }
    public enum Witness { FAREWELL, ENVY, ME_TOO, WATCH }
    private enum After { LETDOWN, HMPH }

    /** Chooser weights: a neighbour being sold outweighs a customer; both are ordinary wants behind real needs and commands. */
    private static final double CUSTOMER_WANT = 60, WITNESS_WANT = 80;
    /** A customer is noticed within RANGE blocks horizontally (and HEIGHT vertically); gone beyond KEEP or out of sight for GONE_TICKS. */
    private static final double RANGE = 8, KEEP = 9, HEIGHT = 4, SALE_RANGE = 10;
    /** A glass stand nearer than STAND_NEAR is already there; GoTo stops once within STAND_REACH (glass) or RETREAT_REACH (shy). */
    private static final double STAND_NEAR = .6, STAND_REACH = Walk.STAND_ARRIVED, RETREAT_REACH = .4;
    private static final int SCAN_TICKS = 10, NOTICE_TICKS = 20, GONE_TICKS = 40, APPROACH_TICKS = 120;
    /** A plea shorter than this was not yet a plea: the customer leaving then is no rejection. */
    private static final int MIN_PLEA = 60;
    /** Moment lengths of the after-beats (droop 4 s, ignore 1.6 s) so a loop never restarts on screen. */
    private static final int LETDOWN_TICKS = 80, HMPH_TICKS = 32;
    /** A neighbour is watched during the fetch and for a short tail after it climbs into the basket. */
    private static final int WITNESS_TICKS = 500, REACTION_TICKS = 160, WITNESS_TAIL = 70;
    /** Rejections remembered at most, and the time after which one is forgotten (project design). */
    private static final int REJECTIONS = 4, FORGIVE_TICKS = 2400;
    /** Small variation between responses whose drives are close. */
    private static final double VARIATION = 3;
    /** Days on the shelf over which the hope of being chosen fades out: three restocks (project design). */
    private static final int HOPE_DAYS = 9;

    private final YukkuriEntity entity;
    private final GoTo.Travel travel = new GoTo.Travel();
    private DriveGoal goal;

    // Passive perception memory written only by clock() / heardSale(): never commits work.
    private UUID seenCustomer, seenSale, heardSale;
    private long nextScan, cooldownUntil, forgiveAt;
    private int rejections;
    /** The last neighbour whose sale it watched: one sale is answered once. */
    private UUID witnessed;

    // Active committed session state.
    private Mode mode;
    private After after;
    private Witness witness;
    private LivingEntity customer;
    private Entity watched;
    private YukkuriEntity departing;
    private BlockPos glass;
    private Vec3 approachGoal;
    private String approachId;
    private boolean moving, pressed;
    private long sessionStart, noticeUntil, performStart, afterUntil, approachDeadline, lastSeen, witnessUntil, departedAt;

    public ShopWindow(YukkuriEntity entity) { this.entity = entity; }

    /** Creates the body's chooser executor once the READY entity is available. */
    public DriveGoal createGoal(YukkuriEntity owner) {
        if (goal == null) goal = new WindowGoal(owner);
        return goal;
    }

    @Override public String ownerId() { return Behaviors.SHOP_WINDOW; }
    @Override public boolean active() { return customer != null || departing != null; }

    /** The behaviour shown while active; the moment rows of these ids carry the clips, faces and symbols. */
    public String activity() {
        if (witness != null) {
            // Envy and "me too" burst out while the neighbour is being fetched, a farewell when it climbs into the basket; otherwise it watches.
            return witness == Witness.FAREWELL && departedAt >= 0 ? Behaviors.WINDOW_FAREWELL
                    : entity.level().getGameTime() - sessionStart >= REACTION_TICKS ? Behaviors.WINDOW_WATCH
                    : witness == Witness.ENVY ? Behaviors.WINDOW_ENVY : witness == Witness.ME_TOO ? Behaviors.WINDOW_APPEAL : Behaviors.WINDOW_WATCH;
        }
        if (after != null) return after == After.LETDOWN ? Behaviors.WINDOW_LETDOWN : Behaviors.WINDOW_HMPH;
        if (noticeUntil > 0) return Behaviors.WINDOW_NOTICE;
        if (moving || pressing()) return mode == Mode.SHY ? Behaviors.WINDOW_SHY : Behaviors.WINDOW_APPROACH;
        return switch (mode) {
            case APPEAL -> Behaviors.WINDOW_APPEAL;
            case SHOW_OFF -> Behaviors.WINDOW_SHOW_OFF;
            case POLITE -> Behaviors.WINDOW_POLITE;
            case PROUD -> Behaviors.WINDOW_PROUD;
            case SHY -> Behaviors.WINDOW_SHY;
            case SULK -> Behaviors.WINDOW_SULK;
            case INSOLENT -> Behaviors.WINDOW_HMPH;
            case NUMB -> Behaviors.WINDOW_WATCH;
        };
    }

    /** The current answer to a customer, or null when it is not at its window (the shop menu shows it). */
    public Mode mode() { return customer != null && after == null ? mode : null; }
    public boolean letDown() { return after == After.LETDOWN; }

    // ---- passive scan clock (look and remember only) ------------------------------------------------------------------

    public void clock() {
        long now = entity.level().getGameTime();
        forgive(now);
        if (now < nextScan) return;
        nextScan = now + SCAN_TICKS;
        if (!stock() || !Senses.awake(entity) || entity.inert()) {
            seenCustomer = null;
            seenSale = null;
            heardSale = null;
            return;
        }
        var prevSale = seenSale;
        var prevCustomer = seenCustomer;
        if (heardSale != null && liveSale(heardSale) == null) heardSale = null;
        var sighted = findSale();
        seenSale = sighted != null ? sighted : heardSale;
        seenCustomer = findCustomer();
        if (seenCustomer != null && !active()) {
            String busy = busy();
            if (busy != null) {
                GameplayLog.limited(entity, "shop", "window_busy." + busy, 600, "window customer unanswered customer={} reason={}",
                        seenCustomer, busy);
            }
        }
        if (!Objects.equals(seenSale, prevSale) || !Objects.equals(seenCustomer, prevCustomer))
            entity.drive().urgent();
    }

    /** Hearing counts as seeing: neighbours in the same shop who hear a sale reaction or call remember it for their chooser. */
    public static void announceSale(ServerLevel level, YukkuriEntity sold) {
        var shop = Custody.view(sold).owner();
        if (shop == null) return;
        for (var o : level.getEntitiesOfClass(YukkuriEntity.class, sold.getBoundingBox().inflate(SALE_RANGE, HEIGHT, SALE_RANGE),
                y -> y != sold && y.isAlive() && ShopTrade.stockOf(y, shop)))
            o.shopWindow().heardSale(sold);
    }

    private void heardSale(YukkuriEntity sold) {
        if (!stock() || !Senses.awake(entity) || entity.inert() || sold.getUUID().equals(witnessed) || !ShopTrade.order(sold)) return;
        if (!Senses.hears(entity, sold.getEyePosition(), null, Cue.DEPARTURE_CRY)) return;
        heardSale = seenSale = sold.getUUID();
        entity.drive().urgent();
    }

    /** Component interrupt handler (FRIGHT, COMMAND, HURT, PET_LOCK, DEATH, REMOVED). */
    public void stop() {
        if (!active()) return;
        cleanup("interrupted");
        if (running()) entity.drive().released(goal);
    }

    private boolean running() {
        if (goal == null) return false;
        var held = entity.drive().held();
        return held != null && held.executor() == goal;
    }

    // ---- chooser executor ---------------------------------------------------------------------------------------------

    private final class WindowGoal extends DriveGoal {
        WindowGoal(YukkuriEntity owner) {
            super(owner);
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override protected boolean eligible() {
            return stock() && ready() && (running() || witnessOfferId() != null || customerOfferId() != null);
        }

        @Override protected List<Desire> wants() {
            if (running()) return List.of(entity.drive().held().desire());
            var out = new ArrayList<Desire>(2);
            var sold = witnessOfferId();
            if (sold != null) {
                out.add(Desire.offer("shop", "window_witness", sold, WITNESS_WANT, 0, Tier.ORDINARY,
                        () -> saleFacts(sold), () -> "sold=" + sold));
            }
            var cust = customerOfferId();
            if (cust != null) {
                out.add(Desire.offer("shop", "window_customer", cust, CUSTOMER_WANT, 0, Tier.ORDINARY,
                        () -> customerFacts(cust), () -> "customer=" + cust));
            }
            return out;
        }

        @Override public boolean refusesWhenDeclined() { return true; }

        @Override public boolean stillValid() {
            if (!stock() || !ready()) return false;
            if (witness != null || after != null) return true;
            // A customer session yields at once to a newly perceived neighbour being sold.
            return customer != null && witnessOfferId() == null;
        }

        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            if (!stock() || !ready()) return false;
            long now = entity.level().getGameTime();
            if (!(offer.desire().target() instanceof UUID id)) return false;
            if ("window_witness".equals(offer.desire().intentId())) {
                var sold = liveSale(id);
                if (sold == null || !(Senses.sees(entity, sold) || id.equals(heardSale))) return false;
                beginWitness(sold, now);
                return true;
            }
            if (now < cooldownUntil) return false;
            var seen = liveCustomer(id);
            if (seen == null || !Senses.sees(entity, seen)) return false;
            if (StatusEvents.trace()) GameplayLog.event(entity, "shop", "window sight customer={}", seen.getUUID());
            beginSession(seen, now);
            return true;
        }

        @Override public ExecutorGate.Step advance() {
            return tickSession(entity.level().getGameTime()) ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
        }

        @Override public void end(String reason) {
            if (active()) cleanup(reason);
        }
    }

    private UUID witnessOfferId() {
        return seenSale != null && !seenSale.equals(witnessed) && liveSale(seenSale) != null ? seenSale : null;
    }

    private UUID customerOfferId() {
        return seenCustomer != null && entity.level().getGameTime() >= cooldownUntil && liveCustomer(seenCustomer) != null
                ? seenCustomer : null;
    }

    private Object saleFacts(UUID id) {
        var s = liveSale(id);
        return s == null ? List.of(id) : List.of(id, s.blockPosition(), ShopTrade.order(s), id.equals(witnessed));
    }

    private Object customerFacts(UUID id) {
        var c = liveCustomer(id);
        return c == null ? List.of(id) : List.of(id, c.blockPosition(), entity.blockPosition());
    }

    // ---- perception & eligibility -------------------------------------------------------------------------------------

    private boolean stock() { return Custody.view(entity).role() == Custody.Role.STOCK; }

    /** Free to answer a customer: awake, fed enough to have no urgent need, on its feet, not handled or held. */
    private boolean ready() { return busy() == null; }

    /** What keeps it from answering, or null. */
    private String busy() {
        if (!entity.isAlive() || entity.inert()) return "inactive";
        if (entity.isPassenger()) return "carried";
        if (entity.isPanicking()) return "panic";
        if (entity.isCommandPlaying()) return "command";
        if (entity.pet().busy()) return "handled";
        if (entity.operations().active()) return "operation";
        if (entity.life().isSleeping()) return "asleep";
        if (entity.life().mealTicks() > 0) return "eating";
        if (entity.life().hasUrgentNeed()) return "urgent_need";
        if (entity.hurtTime > 0) return "hurt";
        if (entity.family().active()) return "family";
        if (entity.isInWaterOrBubble()) return "water";
        return null;
    }

    /** People who come to look at the stock: players and residents. */
    private static boolean isCustomer(LivingEntity e) {
        return e.isAlive() && (e instanceof Player p && !p.isSpectator() || e instanceof HumanNpc n && n.job() == HumanNpc.Job.RESIDENT);
    }

    private double horizontal(Entity e) {
        double dx = e.getX() - entity.getX(), dz = e.getZ() - entity.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private UUID findCustomer() {
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (var c : entity.level().getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(RANGE, HEIGHT, RANGE), ShopWindow::isCustomer)) {
            double d = entity.distanceToSqr(c);
            if (d < bestDistance && horizontal(c) <= RANGE && Senses.sees(entity, c)) { best = c; bestDistance = d; }
        }
        return best == null ? null : best.getUUID();
    }

    private LivingEntity liveCustomer(UUID id) {
        var found = ((ServerLevel) entity.level()).getEntity(id);
        if (!(found instanceof LivingEntity c) || !isCustomer(c) || c.isRemoved() || c.level() != entity.level()) return null;
        return horizontal(c) <= RANGE && Math.abs(c.getY() - entity.getY()) <= HEIGHT ? c : null;
    }

    private boolean present(LivingEntity c) {
        return c != null && isCustomer(c) && !c.isRemoved() && c.level() == entity.level()
                && horizontal(c) <= KEEP && Math.abs(c.getY() - entity.getY()) <= HEIGHT
                && Senses.sees(entity, c);
    }

    private UUID findSale() {
        var shop = Custody.view(entity).owner();
        if (shop == null) return null;
        for (var o : entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(SALE_RANGE, HEIGHT, SALE_RANGE),
                o -> o != entity && o.isAlive() && ShopTrade.order(o) && !o.getUUID().equals(witnessed) && ShopTrade.stockOf(o, shop)))
            if (Senses.sees(entity, o)) return o.getUUID();
        return null;
    }

    private YukkuriEntity liveSale(UUID id) {
        var shop = Custody.view(entity).owner();
        if (shop == null) return null;
        var found = ((ServerLevel) entity.level()).getEntity(id);
        if (!(found instanceof YukkuriEntity o) || o == entity || !o.isAlive() || o.isRemoved() || o.level() != entity.level()) return null;
        return ShopTrade.order(o) && !o.getUUID().equals(witnessed) && ShopTrade.stockOf(o, shop)
                && horizontal(o) <= SALE_RANGE && Math.abs(o.getY() - entity.getY()) <= HEIGHT ? o : null;
    }

    // ---- drives -------------------------------------------------------------------------------------------------------

    /** A reservation keeps hope high. Otherwise time on the shelf and unanswered pleas wear it down. */
    private double hope(ShopRegistry.Deposit deposit) {
        if (deposit != null) return 1;
        int days = Math.max(0, CommodityLife.forSaleDays(entity));
        return Math.clamp(1 - days / (double) HOPE_DAYS, 0, 1) * (1 - .2 * rejections);
    }

    boolean reservationEnded(UUID buyer) {
        if (busy() != null) return false;
        var personality = entity.life().personality();
        if (!personality.temperament().is(Gate.ATTACHED) || personality.relation(buyer).closeness() < BondLevels.TRUST_FAMILIAR) return false;
        entity.playAction("droop");
        Performances.play(entity, "sad.plea_sad", Facts.of("plea_sad"));
        return true;
    }

    private ShopRegistry.Deposit reservation() {
        var shop = ShopTrade.shopOfStock(entity);
        return shop == null ? null : shop.deposit(entity.getUUID());
    }

    private double variation() { return (entity.getRandom().nextDouble() * 2 - 1) * VARIATION; }

    private Mode choose(LivingEntity c) {
        var p = entity.life().personality();
        var bond = p.relation(c.getUUID());
        double esteem = SocialDisposition.selfEsteem(entity);
        double confidence = SocialDisposition.confidence(esteem);
        double wary = SocialDisposition.humanWariness(entity, c, bond);
        double warmth = SocialDisposition.ramp(p.friendliness(), 30, 80);
        double familiar = SocialDisposition.ramp(bond.closeness(), 0, 20);
        var deposit = reservation();
        double hope = hope(deposit);
        var level = (ServerLevel) entity.level();
        var owner = Custody.view(entity).owner();
        var shop = ShopRegistry.get(level).shop(owner);
        var kind = shop == null ? ShopKind.PET : shop.kind;
        if (shop == null && owner != null && level.getEntity(owner) instanceof HumanNpc staff) kind = ShopKind.forStaff(staff);
        if (kind == ShopKind.ONI) {
            double insolence = .45 * p.boldness() + .55 * (100 - p.friendliness()) - 35 * wary + variation();
            double sulk = .5 * p.attachment() + .5 * (100 - p.selfControl()) + 15 * (1 - hope) + variation();
            double numb = .65 * (100 - p.intelligence()) + .35 * (100 - p.boldness()) + variation();
            var chosen = insolence >= sulk && insolence >= numb ? Mode.INSOLENT : sulk >= numb ? Mode.SULK : Mode.NUMB;
            GameplayLog.event(entity, "shop", "window start mode={} customer={} shop_kind=ONI insolence={} sulk={} numb={}",
                    chosen, c.getUUID(), insolence, sulk, numb);
            return chosen;
        }
        // The existing performances compete on comparable weights. Attention-seeking needs hope,
        // good manners and familiarity favour a bow, and wariness can outweigh both.
        double appeal = deposit != null && !deposit.buyer().equals(c.getUUID()) ? 0
                : 32 * hope + 30 * warmth + 24 * confidence - 35 * wary - 18 * familiar + variation();
        double polite = (20 + .4 * p.selfControl() + 20 * warmth + 30 * familiar + 18 * wary)
                * (.7 + .3 * hope) + variation();
        double standTall = confidence * (70 + 24 * (1 - warmth)) * (1 - wary) * (.6 + .4 * hope) + variation();
        double shy = 100 * wary + 20 * (1 - confidence) + variation();
        double sulk = 82 * (1 - hope) + .2 * (100 - p.selfControl()) - 10 + variation();
        Mode chosen = appeal >= standTall && appeal >= shy && appeal >= sulk && appeal >= polite
                ? confidence >= .45 && warmth >= .65 ? Mode.SHOW_OFF : Mode.APPEAL
                : polite >= standTall && polite >= shy && polite >= sulk ? Mode.POLITE
                : standTall >= shy && standTall >= sulk ? Mode.PROUD : shy >= sulk ? Mode.SHY : Mode.SULK;
        GameplayLog.event(entity, "shop", "window start mode={} customer={} kind={} days={} rejections={} hope={} esteem={} wariness={} closeness={} fear={} grade={} friendliness={} self_control={} appeal={} polite={} stand_tall={} shy={} sulk={}",
                chosen, c.getUUID(), c instanceof Player ? "player" : "resident", Math.max(0, CommodityLife.forSaleDays(entity)), rejections,
                hope, esteem, wary, bond.closeness(), bond.fear(), BadgeSocial.visibleRank(entity).id(),
                p.friendliness(), p.selfControl(), appeal, polite, standTall, shy, sulk);
        return chosen;
    }

    private static String round(double v) { return String.format(Locale.ROOT, "%.2f", v); }

    private void forgive(long now) {
        if (rejections > 0 && now >= forgiveAt) { rejections--; forgiveAt = now + FORGIVE_TICKS; }
    }

    // ---- committed session --------------------------------------------------------------------------------------------

    private void beginSession(LivingEntity c, long now) {
        customer = c;
        sessionStart = now;
        noticeUntil = now + NOTICE_TICKS;
        performStart = -1;
        afterUntil = 0;
        lastSeen = now;
        glass = null;
        approachGoal = null;
        approachId = null;
        moving = false;
        pressed = false;
        mode = choose(c);
    }

    private boolean tickSession(long now) {
        if (witness != null) return tickWitness(now);
        if (after != null) {
            if (now >= afterUntil) { finish(now); return false; }
            return true;
        }
        if (noticeUntil > 0) {
            look(customer);
            if (now >= noticeUntil) afterNotice(now);
            return active();
        }
        if (moving) return tickApproach(now);
        if (pressing()) return true;
        return tickPerform(now);
    }

    private void afterNotice(long now) {
        noticeUntil = 0;
        if (!present(customer)) { leave(now, "customer_left"); return; }
        switch (mode) {
            case APPEAL, SHOW_OFF -> {
                entity.speak("shop_appeal");
                if (!toGlass(now) && !startGlassPress()) beginPerformance(now);
            }
            case POLITE -> { entity.speak("hello"); beginPerformance(now); }
            case PROUD -> { if (BadgeSocial.visibleRank(entity).id() > 0) entity.speak("badge_proud"); beginPerformance(now); }
            case SHY -> { entity.speak("shy"); if (!retreat(now)) beginPerformance(now); }
            case SULK -> { entity.speak("request_sulk"); beginPerformance(now); }
            case INSOLENT, NUMB -> beginPerformance(now);
        }
    }

    /** Moves to the body's side of the glass pane via the shared {@link GoTo.Travel}; false when already there or in the open. */
    private boolean toGlass(long now) {
        var hit = GlassSight.glassBetween(entity, entity.getEyePosition(), customer);
        if (hit == null) return false;
        glass = hit.getBlockPos().immutable();
        var stand = GlassSight.stand(entity, customer, glass);
        if (stand == null || entity.distanceToSqr(stand) <= STAND_NEAR * STAND_NEAR) return false;
        return startApproach("window_glass", stand, now);
    }

    /** A shy one backs away inside its pen via the shared {@link GoTo.Travel}; otherwise it hides its face where it is. */
    private boolean retreat(long now) {
        var away = DefaultRandomPos.getPosAway(entity, 3, 1, customer.position());
        if (away == null || entity.distanceToSqr(away) <= 1) return false;
        return startApproach("window_retreat", away, now);
    }

    private boolean startApproach(String id, Vec3 to, long now) {
        if (!travel.admits(entity, to)) return false;
        approachId = id;
        approachGoal = to;
        approachDeadline = now + APPROACH_TICKS;
        moving = true;
        return true;
    }

    private boolean tickApproach(long now) {
        double reach = "window_glass".equals(approachId) ? STAND_REACH : RETREAT_REACH;
        var result = travel.tick(approachId, entity, approachGoal, 1.1, approachDeadline,
                () -> entity.position().subtract(approachGoal).horizontalDistanceSqr() <= reach * reach
                        && Math.abs(entity.getY() - approachGoal.y) <= .25);
        if (result == IntentRunner.Result.RUNNING) return true;
        boolean arrived = result == IntentRunner.Result.DONE;
        if (!arrived) {
            GameplayLog.limited(entity, "shop", "window_walk_ended", 200, "window walk ended mode={} outcome={}", mode, result);
        }
        moving = false;
        approachGoal = null;
        if (arrived && "window_glass".equals(approachId) && startGlassPress()) return true;
        beginPerformance(now);
        return true;
    }

    /** Real contact at the glass once before pleading: squashes the face onto the pane through {@link GlassPress}. */
    private boolean startGlassPress() {
        if (pressed || mode != Mode.APPEAL && mode != Mode.SHOW_OFF || !present(customer)) return false;
        var press = GlassPress.toward(entity, customer);
        if (press == null || !entity.motor().run(this, press)) return false;
        pressed = true;
        return true;
    }

    private boolean pressing() {
        return entity.motor().owner() == this && entity.motor().current() != null;
    }

    private void beginPerformance(long now) {
        if (performStart < sessionStart) { performStart = now; lastSeen = now; }
    }

    private boolean tickPerform(long now) {
        if (performStart < sessionStart) beginPerformance(now);
        boolean here = present(customer);
        if (here) lastSeen = now;
        else if (now - lastSeen > GONE_TICKS) { leave(now, "customer_left"); return active(); }
        var p = entity.life().personality();
        // Attention span (project design): 20-50 s, longer for the bold and the friendly.
        if (now - sessionStart > 400 + 4L * p.boldness() + 2L * p.friendliness() && here) {
            leave(now, "attention_spent");
            return active();
        }
        look(customer);
        if (here && (mode == Mode.APPEAL || mode == Mode.SHOW_OFF)) {
            var hit = GlassSight.glassBetween(entity, entity.getEyePosition(), customer);
            if (hit != null && !hit.getBlockPos().equals(glass)) {
                var stand = GlassSight.stand(entity, customer, hit.getBlockPos());
                if (stand != null && entity.distanceToSqr(stand) > 1 && startApproach("window_glass", stand, now)) {
                    glass = hit.getBlockPos().immutable();
                }
            }
        }
        return true;
    }

    private void leave(long now, String reason) {
        boolean pleaded = reason.equals("customer_left") && performStart >= sessionStart
                && (mode == Mode.APPEAL || mode == Mode.SHOW_OFF) && now - performStart >= MIN_PLEA;
        boolean reserved = pleaded && reservedByCustomer();
        if (pleaded && !reserved) {
            rejections = Math.min(REJECTIONS, rejections + 1);
            forgiveAt = now + FORGIVE_TICKS;
            logEnd(reason, now, false);
            entity.speak("plea_sad");
            after = After.LETDOWN;
            afterUntil = now + LETDOWN_TICKS;
        } else if (mode == Mode.PROUD && performStart >= sessionStart && reason.equals("customer_left")) {
            logEnd(reason, now, false);
            after = After.HMPH;
            afterUntil = now + HMPH_TICKS;
        } else {
            logEnd(reason, now, reserved);
            finish(now);
        }
    }

    private boolean reservedByCustomer() {
        var deposit = reservation();
        return deposit != null && deposit.buyer().equals(customer.getUUID());
    }

    private void finish(long now) {
        stopMotion("shop_window_done");
        // A short rest before it answers anyone again: 15-45 s, shorter for the bold (project design).
        cooldownUntil = now + 300 + 6L * (100 - entity.life().personality().boldness());
        clear();
    }

    private void cleanup(String reason) {
        long now = entity.level().getGameTime();
        if (witness != null) {
            GameplayLog.event(entity, "shop", "window witness end kind={} reason=interrupted departed={} ticks={}", witness,
                    departedAt >= 0, now - sessionStart);
        } else if (customer != null && after == null) {
            String endReason = witnessOfferId() != null ? "witness" : "interrupted";
            logEnd(endReason, now, false);
        }
        stopMotion("shop_window_stopped");
        clear();
        cooldownUntil = Math.max(cooldownUntil, now + 100);
    }

    // ---- a neighbour being sold ---------------------------------------------------------------------------------------

    private void beginWitness(YukkuriEntity sold, long now) {
        var level = (ServerLevel) entity.level();
        witnessed = sold.getUUID();
        if (sold.getUUID().equals(heardSale)) heardSale = null;
        // The buyer is whoever holds the sale; it may be away (an operator's purchase) or out of sight.
        var buyer = sold.pet().lockedBy() == null ? null : level.getPlayerByUUID(sold.pet().lockedBy());
        var p = entity.life().personality();
        var peerBond = p.relation(sold.getUUID());
        var buyerBond = p.relation(buyer == null ? null : buyer.getUUID());
        double peerWariness = SocialDisposition.wariness(entity, peerBond);
        double buyerWariness = buyer == null ? 0 : SocialDisposition.humanWariness(entity, buyer, buyerBond);
        double esteem = SocialDisposition.selfEsteem(entity);
        double confidence = SocialDisposition.confidence(esteem);
        var deposit = reservation();
        double hope = hope(deposit);
        boolean kin = Bonds.kin(entity, sold, EnumSet.of(Bonds.Kin.BIO, Bonds.Kin.CARE, Bonds.Kin.MATE));
        boolean friend = peerBond.closeness() >= BondLevels.AFFINITY_CLOSE;
        int rank = BadgeSocial.visibleRank(entity).id(), soldRank = BadgeSocial.visibleRank(sold).id();
        double envy = (.65 * SocialDisposition.ramp(soldRank - rank, 0, 3)
                + .45 * confidence * (1 - SocialDisposition.ramp(p.friendliness(), 35, 75))
                + .2 * SocialDisposition.ramp(-peerBond.closeness(), 0, 20)) * (1 - peerWariness);
        double join = buyer != null && (deposit == null || deposit.buyer().equals(buyer.getUUID())) && present(buyer)
                ? hope * (1 - buyerWariness) * (.65 * confidence + .35 * SocialDisposition.ramp(buyerBond.closeness(), 0, 20)) : 0;
        witness = (kin || friend) && peerWariness < .5 ? Witness.FAREWELL
                : envy >= .4 && envy >= join ? Witness.ENVY : join >= .35 ? Witness.ME_TOO : Witness.WATCH;
        departing = sold;
        watched = witness == Witness.ME_TOO ? buyer : sold;
        sessionStart = now;
        witnessUntil = now + WITNESS_TICKS;
        departedAt = -1;
        switch (witness) {
            case ENVY -> {
                look(sold);
                entity.speak(BadgeSocial.reactionLine(entity, "badge_envy", sold));
            }
            case ME_TOO -> entity.speak("shop_appeal");
            default -> {}
        }
        GameplayLog.event(entity, "shop", "window witness kind={} sold={} kin={} friend={} buyer={} grade={} sold_grade={} esteem={} wariness={} closeness={} fear={} buyer_wariness={} buyer_closeness={} hope={}",
                witness, sold.getUUID(), kin, friend, buyer == null ? null : buyer.getUUID(), rank, soldRank, round(esteem),
                round(peerWariness), peerBond.closeness(), peerBond.fear(), round(buyerWariness), buyerBond.closeness(), round(hope));
    }

    private boolean tickWitness(long now) {
        if (departedAt < 0 && (!departing.isAlive() || departing.isRemoved() || !ShopTrade.order(departing))) {
            var custody = YukkuriWorldData.get((ServerLevel) entity.level());
            if (custody.isCaptured(departing.getUUID())) {
                departedAt = now;
                if (witness != Witness.ME_TOO) watched = basketHolder(custody);
            } else {
                GameplayLog.event(entity, "shop", "window witness end kind={} reason=sale_off ticks={}", witness, now - sessionStart);
                witnessed = null;
                finish(now);
                return false;
            }
        }
        if (watched != null && watched.isAlive() && !watched.isRemoved() && watched.level() == entity.level()) look(watched);
        if (now >= witnessUntil || departedAt >= 0 && now - departedAt >= WITNESS_TAIL) {
            GameplayLog.event(entity, "shop", "window witness end kind={} reason={} ticks={}", witness,
                    departedAt >= 0 ? "departed" : "timeout", now - sessionStart);
            finish(now);
            return false;
        }
        return true;
    }

    /** The staff member holding this particular animal's basket, or null. */
    private Entity basketHolder(YukkuriWorldData custody) {
        return entity.level().getEntitiesOfClass(HumanNpc.class, departing.getBoundingBox().inflate(4),
                        n -> n.isAlive() && CarrierContents.tokens(n.getMainHandItem()).stream()
                                .anyMatch(token -> departing.getUUID().equals(custody.captiveIdentity(token))))
                .stream().findFirst().orElse(null);
    }

    // ---- shared -------------------------------------------------------------------------------------------------------

    private void look(Entity target) { if (target != null) entity.getLookControl().setLookAt(target, 30, 30); }

    private void stopMotion(String why) {
        travel.stop();
        if (entity.motor().owner() == this) entity.motor().cancel(this, why);
    }

    private void clear() {
        mode = null;
        after = null;
        witness = null;
        customer = null;
        watched = null;
        departing = null;
        glass = null;
        approachGoal = null;
        approachId = null;
        moving = false;
        pressed = false;
        noticeUntil = 0;
        afterUntil = 0;
        approachDeadline = 0;
        witnessUntil = 0;
        departedAt = -1;
    }

    private void logEnd(String reason, long now, boolean reserved) {
        long performTicks = performStart < sessionStart ? 0 : now - performStart;
        GameplayLog.event(entity, "shop", "window end mode={} reason={} ticks={} rejections={} customer={} perform_ticks={} reserved={}",
                mode, reason, now - sessionStart, rejections, customer.getUUID(), performTicks, reserved);
    }
}
