package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.Ousting;
import io.github.longshou.mcyukkuri.mind.Ousting.Answer;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.event.HomeClaimData.Claim;
import io.github.longshou.mcyukkuri.event.HomeClaimData.Stage;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.TownAware;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.NestComfort;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.PetNestBlock;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.world.SearchBudget;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.IdentityHashMap;
import java.util.WeakHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import io.github.longshou.mcyukkuri.settlement.Grazing;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import java.util.Locale;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * Home declaration (L16/L21 pattern): a wild family claims a player's house or crop field, may get walled in,
 * and ends by being driven off, adopted, settling, collapsing from hunger, or being left alone. No food or kin is created.
 */
public final class HomeClaim {
    private static final int TICK = 10, WITNESS = 24;
    // Claim data stays authoritative; this weak table only remembers completed member identities.
    private static final Map<MinecraftServer,Map<Claim,Set<UUID>>> SETTLE_PROGRESS=new IdentityHashMap<>();
    private static Map<Claim,Set<UUID>> progress(MinecraftServer server) {
        return SETTLE_PROGRESS.computeIfAbsent(server,ignored -> new WeakHashMap<>());
    }
    private static void cancelSettle(ServerLevel level,Claim claim) {
        cancelSettle(level.getServer(),claim);
    }
    private static void cancelSettle(MinecraftServer server,Claim claim) {
        var values=SETTLE_PROGRESS.get(server);
        if(values!=null)values.remove(claim);
    }
    public static void stopped(ServerStoppedEvent event) { SETTLE_PROGRESS.remove(event.getServer()); }
    /**
     * Playground field clear only (command/PlaygroundTools): ends every claim sited in {@code box} or held by one of the removed
     * {@code members} without leaving cooldowns, then drops those records, member cooldowns and the region cooldowns over the box.
     */
    public static void forget(ServerLevel level, AABB box, Set<UUID> members) {
        var data=HomeClaimData.get(level); long now=level.getGameTime();
        for (Claim c:data.active()) if (HomeClaimData.touches(c,level.dimension(),box,members)) {
            cancelSettle(level,c); data.end(c,"playground_cleared",now,0,0);
        }
        data.forget(level.dimension(),box,members);
    }
    private static final int MEMBER_COOLDOWN = 6000; // [original]
    private record Enclosure(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, boolean food) {}

    // --- membership -------------------------------------------------------------------------------------------
    public static Claim of(YukkuriEntity e) {
        if (!(e.level() instanceof ServerLevel level)) return null;
        Claim c=HomeClaimData.get(level).forMember(e.getUUID(),claim -> claim.site.dimension().equals(level.dimension()));
        return c!=null && c.active() && c.site.dimension().equals(level.dimension()) ? c : null;
    }
    public static boolean holds(YukkuriEntity e) { return of(e)!=null; }
    public static boolean retreating(YukkuriEntity e) {
        Claim claim = of(e);
        return claim != null && claim.stage == Stage.RETREAT && away(e, claim, false);
    }
    /** A member whose claim just ended waits the same cooldown on the ordinary nest path, so a driven-off squatter cannot re-take the bed. */
    public static boolean cooling(YukkuriEntity e) {
        return e.level() instanceof ServerLevel level && HomeClaimData.get(level).cooling(e.getUUID(),level.getGameTime());
    }

    // --- discovery --------------------------------------------------------------------------------------------
    private static boolean needsHome(YukkuriEntity e) {
        return e.family().adult() && e.life().home()==null && e.habitat().shelter()==null;
    }
    /** A jump delays action decisions, not membership or site discovery. */
    private static boolean decisionReady(YukkuriEntity e) { return e.onGround(); }
    static boolean eligible(YukkuriEntity e) {
        return e.isAlive() && !e.profile().houseBody() && !e.profile().dangerToYukkuri() && !e.profile().aquatic()
                && (e.status().identity()==Identity.STRAY || e.status().identity()==Identity.WILD_FAMILY)
                && WildEvents.availableForHome(e);
    }
    private static List<YukkuriEntity> family(YukkuriEntity e) {
        var level=(ServerLevel)e.level(); var kin=FamilyData.get(level);
        List<YukkuriEntity> found=level.getEntitiesOfClass(YukkuriEntity.class,e.getBoundingBox().inflate(8),p -> p!=e && eligible(p)
                && (Bonds.careKin(e, p) || p.getUUID().equals(e.family().partner())) && WildEvents.recognizes(e,p)).stream()
                .sorted(Comparator.comparingDouble(e::distanceToSqr)).limit(5).toList();
        List<YukkuriEntity> all=new ArrayList<>(); all.add(e); all.addAll(found); return all;
    }
    private static boolean crop(ServerLevel level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof CropBlock && level.getBlockState(pos.below()).is(Blocks.FARMLAND);
    }
    private static boolean house(BlockState s) {
        return s.is(BlockTags.BEDS) || s.is(BlockTags.DOORS) || s.is(Blocks.CRAFTING_TABLE) || s.is(Blocks.CHEST) || s.is(Blocks.FURNACE);
    }
    /** A dry standing spot beside a human house block (covered) or crop, outside villages; routes are chosen after landing. */
    private static BlockPos locate(YukkuriEntity e, BlockPos center) {
        var level=(ServerLevel)e.level(); List<BlockPos> anchors=new ArrayList<>();
        for (BlockPos p:BlockPos.betweenClosed(center.offset(-10,-4,-10),center.offset(10,4,10))) {
            if (!level.hasChunkAt(p)) continue;
            var state=level.getBlockState(p);
            if (crop(level,p,state) || house(state)) anchors.add(p.immutable());
        }
        anchors.sort(Comparator.comparingDouble(p -> p.distSqr(center)));
        for (BlockPos anchor:anchors.stream().limit(24).toList()) {
            if (TownAware.inTown(level, anchor)) continue;
            boolean farm=crop(level,anchor,level.getBlockState(anchor));
            List<BlockPos> stands=new ArrayList<>();
            for (BlockPos stand:BlockPos.betweenClosed(anchor.offset(-2,-1,-2),anchor.offset(2,1,2)))
                if (e.life().dryStand(stand) && (farm || e.life().covered(stand))) stands.add(stand.immutable());
            stands.sort(Comparator.comparingDouble(p -> p.distSqr(anchor)));
            if (!stands.isEmpty()) return stands.getFirst();
        }
        return null;
    }
    /** Pure read of an empty better bed or house block this adult may move into; started as an offer by HomeClaimGoal. */
    static BlockPos occupationCandidate(YukkuriEntity e) {
        if (!(e.level() instanceof ServerLevel level) || !YukkuriConfig.HOME_CLAIMS.get() || !e.family().adult() || !eligible(e)) return null;
        if (HomeClaimData.get(level).cooling(e.getUUID(), level.getGameTime())) return null;
        Player player = level.getNearestPlayer(e, WITNESS);
        var better = betterHome(e, level, player);
        if (better == null) return null;
        boolean bed = level.getBlockEntity(better) instanceof CareBlockEntity;
        var members = bed ? List.of(e) : family(e);
        boolean ok = bed ? movesInto(e, (CareBlockEntity) level.getBlockEntity(better))
                : wholeHousehold(level, members) && members.stream().noneMatch(ParentCarry::needsCarry);
        return ok ? better : null;
    }
    /** Commits a previously offered home occupation after rechecking the live site and household. */
    static boolean beginOccupation(YukkuriEntity e, BlockPos site) {
        if (!(e.level() instanceof ServerLevel level) || !site.equals(occupationCandidate(e))) return false;
        Player player = level.getNearestPlayer(e, WITNESS);
        boolean bed = level.getBlockEntity(site) instanceof CareBlockEntity;
        var members = bed ? List.of(e) : family(e);
        var claim = begin(level, members, site, player, false, true);
        if (claim == null) return false;
        GameplayLog.event(e, "home-claim", "occupation chosen site={} kind={} previous={}", site, bed ? "bed" : "house", e.life().home());
        return true;
    }
    /** Called from {@link WildEvents#discover} for an available wild adult; true when a household claim started. */
    public static boolean discover(YukkuriEntity e) {
        if (!(e.level() instanceof ServerLevel level) || !YukkuriConfig.HOME_CLAIMS.get() || !e.family().adult() || !eligible(e)) return false;
        Player player=level.getNearestPlayer(e,WITNESS);
        var data=HomeClaimData.get(level);
        if (data.cooling(e.getUUID(),level.getGameTime())) return false;
        if (!needsHome(e) || player==null || !player.isAlive() || player.isSpectator()
                || e.getRandom().nextInt(YukkuriConfig.HOME_CLAIM_CHANCE.get())!=0) return false;
        List<YukkuriEntity> members=family(e);
        if (members.size()<2) return false;
        BlockPos stand=locate(e,e.blockPosition());
        return stand!=null && begin(level,members,stand,player,false,false)!=null;
    }
    /** The grade of the bed it has now; 1 with none. */
    private static int homeGrade(YukkuriEntity e, ServerLevel level) {
        var current=e.life().home();
        return current!=null&&current.dimension().equals(level.dimension())
                &&level.hasChunkAt(current.pos())&&level.getBlockEntity(current.pos()) instanceof CareBlockEntity bed?bed.grade():1;
    }
    /** Why this adult would take the bed for itself: it is better than what it has, and no unweaned young keeps it where it is. */
    private static boolean movesInto(YukkuriEntity e, CareBlockEntity bed) {
        return !e.family().tendsUnweaned() && bed.grade()>homeGrade(e,(ServerLevel)e.level());
    }
    private static BlockPos betterHome(YukkuriEntity e, ServerLevel level, Player player) {
        var personality=e.life().personality();
        LivingEntity human=player!=null&&player.isAlive()&&!player.isSpectator()&&e.hasLineOfSight(player)?player:null;
        for(var resident:level.getEntitiesOfClass(HumanNpc.class,e.getBoundingBox().inflate(10),p->p.isAlive()&&e.hasLineOfSight(p)))
            if(human==null||e.distanceToSqr(resident)<e.distanceToSqr(human))human=resident;
        var contact=SocialDisposition.contact(e,human);
        double greed=.45*personality.boldness()/100+.35*(1-personality.friendliness()/100.0)
                +.20*SocialDisposition.confidence(contact.esteem())-.55*contact.wariness();
        if(greed<.38 || human!=null&&e.distanceToSqr(human)<36&&personality.temperament().is(Gate.PATIENT)) return null;
        int grade=homeGrade(e,level);
        var origin=e.blockPosition();
        BlockPos best=null; double score=0;
        for(var pos:BlockPos.betweenClosed(origin.offset(-8,-2,-8),origin.offset(8,2,8))) {
            if(!level.hasChunkAt(pos))continue;
            var state=level.getBlockState(pos);
            if(state.getBlock() instanceof PetNestBlock && level.getBlockEntity(pos) instanceof CareBlockEntity bed
                    && bed.grade()>grade && bed.resident()==null && bed.canClaim(e)) {
                double gain=NestComfort.read(e,bed.grade()).surplus()-NestComfort.read(e,grade).surplus();
                var stand=NestDoorway.stand(e,bed);
                double rank=gain*3-e.distanceToSqr(Vec3.atCenterOf(pos))*.02;
                if(rank>score&&stand!=null&&visible(e,stand)&&SurfaceApproach.canApproach(e,stand)) {
                    best=pos.immutable();score=rank;
                }
            } else if (grade==1&&house(state)&&!state.is(BlockTags.DOORS)&&!TownAware.inTown(level, pos)) {
                for(var side:Direction.Plane.HORIZONTAL) {
                    var stand=pos.relative(side);
                    double rank=2-e.distanceToSqr(Vec3.atCenterOf(stand))*.02;
                    if(rank>score&&indoors(e,stand)&&visible(e,Vec3.atCenterOf(stand))&&e.life().reachable(stand,false)) {
                        best=stand.immutable();score=rank;
                    }
                }
            }
        }
        return best;
    }
    private static boolean visible(YukkuriEntity body,Vec3 point) {
        return body.level().clip(new ClipContext(body.getEyePosition(),point,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,body)).getType()==HitResult.Type.MISS;
    }
    private static boolean indoors(YukkuriEntity body,BlockPos at) {
        if(!body.life().dryStand(at)||!body.life().covered(at)||body.level().getBlockState(at).is(BlockTags.DOORS))return false;
        int inside=0;
        for(var side:Direction.Plane.HORIZONTAL)if(body.life().covered(at.relative(side)))inside++;
        return inside>=3 && ShelterBlock.shelter(body.level(),at)==null;
    }
    private static boolean wholeHousehold(ServerLevel level, List<YukkuriEntity> members) {
        var ids=members.stream().map(YukkuriEntity::getUUID).collect(Collectors.toSet());
        var family=FamilyData.get(level);
        for(var member:members) {
            var habitat=member.habitat();
            var den=habitat.shelter();
            if(habitat.unavailable() || den!=null && !ids.containsAll(den.residentIds()))return false;
            var mate=family.person(member.family().partner());
            if(mate!=null && mate.status==FamilyData.Status.ALIVE && !ids.contains(mate.id))return false;
            for(var id:family.children(member.getUUID())) {
                var child=family.person(id);
                if(ids.contains(id)||child.status!=FamilyData.Status.ALIVE||!family.acknowledgesChild(member.getUUID(),id))continue;
                if(level.getEntity(id) instanceof YukkuriEntity young ? young.childhood().shouldStayWithParents()
                        : !child.lastStage().equals("adult"))return false;
            }
        }
        return true;
    }
    /** Admin entry: nearest eligible wild family to {@code origin} claims a site near {@code origin}, skipping chance and cooldowns. */
    public static Claim startAt(ServerLevel level, BlockPos origin, Player player) {
        var near=level.getEntitiesOfClass(YukkuriEntity.class,new AABB(origin).inflate(32),p -> p.family().adult() && eligible(p)).stream()
                .sorted(Comparator.comparingDouble(p -> p.blockPosition().distSqr(origin))).toList();
        for (YukkuriEntity e:near) {
            List<YukkuriEntity> members=family(e);
            if (members.size()<2) continue;
            BlockPos stand=locate(e,origin);
            if (stand==null) continue;
            Claim c=begin(level,members,stand,player,true,false);
            if (c!=null) return c;
        }
        return null;
    }
    private static Claim begin(ServerLevel level, List<YukkuriEntity> members, BlockPos stand, Player player, boolean force, boolean occupation) {
        var data=HomeClaimData.get(level); long now=level.getGameTime();
        GlobalPos site=GlobalPos.of(level.dimension(),stand);
        if (!force && (data.regionBlocked(site,now) || members.stream().anyMatch(m -> data.cooling(m.getUUID(),now)))) return null;
        if (members.stream().anyMatch(m -> !eligible(m))) return null;
        List<UUID> ids=members.stream().map(YukkuriEntity::getUUID).toList();
        Claim c=data.start(ids,site,player==null?null:player.getUUID(),occupation);
        if (c==null) return null;
        for (var m:members) { m.setPersistenceRequired(); m.social().stop(); m.dailyLife().stop(); }
        return c;
    }

    // --- progress ---------------------------------------------------------------------------------------------
    public static void tick(ServerTickEvent.Post event) {
        var server=event.getServer();
        if (server.overworld().getGameTime()%TICK!=0) return;
        var data=HomeClaimData.get(server.overworld());
        // Passive display refresh: no decision, action or body change. Retained damage outlives interruptions.
        for(var c:data.all()) {
            var level=server.getLevel(c.site.dimension());
            if(level!=null)c.panes.forEach((pane,damage)->damage.display(level,pane,c.paneDisplayId(pane)));
        }
        var active=data.active();
        for(var c:new ArrayList<>(progress(server).keySet())) {
            if(!active.contains(c)||c.stage!=Stage.HOLD) {
                cancelSettle(server,c);
            }
        }
        for (Claim c:active) {
            ServerLevel level=server.getLevel(c.site.dimension());
            if (level!=null) advance(level,data,c);
            else { cancelSettle(server,c); supervise(server,null,data,c,List.of(),EventWatchdog.Availability.PARTICIPANT_UNAVAILABLE); }
        }
    }
    private static boolean supervise(MinecraftServer server, ServerLevel level, HomeClaimData data, Claim c,
                                     List<YukkuriEntity> alive, EventWatchdog.Availability availability) {
        boolean expired=c.supervision.observe(server.overworld().getGameTime(),availability,level);
        data.setDirty();
        if(!expired)return true;
        cancelSettle(server,c);
        long region=(c.result.equals("driven_off")?3L:1L)*YukkuriConfig.HOME_CLAIM_REGION_COOLDOWN.get();
        data.end(c,c.supervision.timeoutReason(),c.supervision.originTime(),MEMBER_COOLDOWN,region);
        for(var y:alive)y.getNavigation().stop();
        return false;
    }
    private static void advance(ServerLevel level, HomeClaimData data, Claim c) {
        if (!c.active()) {cancelSettle(level,c);return;}
        long now=level.getGameTime(); var family=FamilyData.get(level);
        List<YukkuriEntity> alive=new ArrayList<>();
        for (UUID id:c.members) {
            if (level.getEntity(id) instanceof YukkuriEntity y && y.isAlive()) { alive.add(y); continue; }
            if(c.stage==Stage.RETREAT&&YukkuriWorldData.get(level).isCaptured(id))continue;
            var person=family.person(id);
            if (person!=null && (person.status==FamilyData.Status.DEAD || person.status==FamilyData.Status.REMOVED || person.status==FamilyData.Status.LOST)) continue;
            cancelSettle(level,c);
            supervise(level.getServer(),level,data,c,alive,EventWatchdog.Availability.PARTICIPANT_UNAVAILABLE);
            return; // Unloaded, captured or in another dimension: pause, never count it as a death.
        }
        if (alive.isEmpty()) { finish(level,data,c,alive,c.stage==Stage.RETREAT?"":"perished"); return; }
        if (alive.stream().anyMatch(y -> !level.isPositionEntityTicking(y.blockPosition()))) {
            cancelSettle(level,c);
            supervise(level.getServer(),level,data,c,alive,EventWatchdog.Availability.PARTICIPANT_UNAVAILABLE); return;
        }
        if(!supervise(level.getServer(),level,data,c,alive,EventWatchdog.Availability.AVAILABLE))return;
        c.ticks+=TICK; c.stageTicks+=TICK; data.setDirty();
        switch (c.stage) {
            case GATHER -> {
                if (c.ticks>1200) { finish(level,data,c,alive,"never_arrived"); return; }
                boolean house=houseOccupation(level,c);
                if(house && !alive.stream().allMatch(y -> y.onGround()&&insideClaimedHouse(y,c)))return;
                var first=alive.stream().filter(y -> y.family().adult()&&mayAct(y)&&(house||arrived(y,c))
                        &&(y.quiet()||c.ticks>=400)).findFirst().orElse(null);
                if (first!=null) declare(level,c,first,alive);
            }
            case HOLD, ENCLOSED, COLLAPSING -> hold(level,data,c,alive,now);
            case RETREAT -> {
                var spot=Vec3.atBottomCenterOf(c.site.pos());
                if (c.stageTicks>=600 || alive.stream().allMatch(y -> y.distanceToSqr(spot)>=256))
                    finish(level,data,c,alive,"");
            }
            default -> { }
        }
    }
    private static void declare(ServerLevel level, Claim c, YukkuriEntity first, List<YukkuriEntity> alive) {
        if(c.occupation && level.getBlockEntity(c.site.pos()) instanceof CareBlockEntity bed) {
            // It may have been given a home, or young to nurse there, while walking over: then it has no reason left.
            if(!movesInto(first,bed) || !first.life().assignHome(c.site)) {
                finish(level,HomeClaimData.get(level),c,alive,"occupation_refused");
                return;
            }
        } else if(c.occupation) {
            if(!wholeHousehold(level,alive) || !YukkuriLife.assignNaturalHomeTogether(c.site.pos(),alive)) {
                finish(level,HomeClaimData.get(level),c,alive,"occupation_refused");
                return;
            }
        }
        c.declared=true; stage(level,c,Stage.HOLD);
        declareHome(first, c.site.pos());
        for (var y:alive) if (y!=first) Performances.playNoticed(y, "joy.home_accepted", Facts.of("")); // the family seeing the home declared: a glad face, not a stranger's greeting
    }
    public static void declareHome(YukkuriEntity speaker, BlockPos site) {
        String style = speaker.speechStyle();
        Facts facts = Facts.of("home_declare").band(style).whenSpoken(spoken -> GameplayLog.event(speaker, "home-claim",
                "declared site={} spoken={} style={} clip={}", site, spoken, style,
                speaker.reactionAction() == null ? "" : speaker.reactionAction().id()));
        if (Performances.play(speaker, "joy.declare_home", facts)) {
            SurfaceApproach.halt(speaker);
            GameplayLog.event(speaker, "home-claim", "declaration started site={} style={} clip={}", site, style,
                    speaker.reactionAction() == null ? "" : speaker.reactionAction().id());
        }
    }

    public static boolean declaring(YukkuriEntity body) {
        var action = body.reactionAction();
        return action == YukkuriAction.HOME_DECLARE || action == YukkuriAction.HOME_DECLARE_TIMID
                || action == YukkuriAction.PROUD && body.reactingTo("home_declare");
    }

    public static void interruptDeclaration(YukkuriEntity body) {
        if (declaring(body)) {
            body.cancelReaction();
            body.interruptSpeech();
        }
    }
    private static void hold(ServerLevel level, HomeClaimData data, Claim c, List<YukkuriEntity> alive, long now) {
        c.holdTicks+=TICK;
        if(c.occupation) {
            if(alive.stream().noneMatch(y->c.site.equals(y.life().home()))
                    || (level.getBlockEntity(c.site.pos()) instanceof CareBlockEntity bed
                        ? alive.stream().noneMatch(y->bed.owns(y.getUUID())) : !indoors(alive.getFirst(),c.site.pos()))) {
                for(var y:alive)if(c.site.equals(y.life().home()))y.life().releaseHome();
                finish(level,data,c,alive,"occupation_lost");
            }
            return;
        }
        if (c.holdTicks%200==0) {
            Enclosure walls=YukkuriConfig.HOME_CLAIM_ENCLOSURE.get() ? enclosure(alive.getFirst(),c.site.pos()) : null;
            if (walls!=null) {
                c.hasBox=true; c.minX=walls.minX; c.minY=walls.minY; c.minZ=walls.minZ; c.maxX=walls.maxX; c.maxY=walls.maxY; c.maxZ=walls.maxZ;
                c.foodInside=walls.food;
                if (c.stage==Stage.HOLD) stage(level,c,Stage.ENCLOSED);
                else if (c.stage==Stage.COLLAPSING && alive.stream().noneMatch(y -> y.life().nutrition()<30)) stage(level,c,Stage.ENCLOSED);
                if (c.stage==Stage.ENCLOSED && !c.foodInside && alive.stream().anyMatch(y -> y.life().nutrition()<30)) stage(level,c,Stage.COLLAPSING);
            } else if (c.stage!=Stage.HOLD) { // The pen was opened (or never closed again): back to plain holding.
                c.hasBox=false; c.foodInside=true; c.quarrels=0; stage(level,c,Stage.HOLD);
            }
        }
        if(c.stage!=Stage.HOLD)cancelSettle(level,c);
        if (c.stage==Stage.COLLAPSING && c.stageTicks%400==200) {
            quarrel(level,alive); c.quarrels++;
            if (c.quarrels>=5) { finish(level,data,c,alive,"family_collapsed"); return; }
        }
        if (c.stage==Stage.HOLD && c.holdTicks>=YukkuriConfig.HOME_CLAIM_SETTLE_TICKS.get()) {
            var done=progress(level.getServer()).computeIfAbsent(c,ignored->new HashSet<>());
            var next=alive.stream().filter(y->!done.contains(y.getUUID())).findFirst().orElse(null);
            if(next==null) { finish(level,data,c,alive,"settled"); return; }
            // Each member keeps its own FIND_HOME ticket and cursor. A deferred member must
            // retain the claim's position instead of making a virtual batch lease too large to admit.
            if(next.habitat().findHome()==SearchBudget.Result.DEFERRED)return;
            done.add(next.getUUID());
            if(alive.stream().allMatch(y->done.contains(y.getUUID())))finish(level,data,c,alive,"settled");
        }
    }
    private static void quarrel(ServerLevel level, List<YukkuriEntity> alive) {
        var relations=YukkuriWorldData.get(level);
        for (var y:alive) if (!y.family().adult()) Performances.playNoticed(y, "sad.quarrel_child_hungry", Facts.of("hungry"));
        var adults=alive.stream().filter(y -> y.family().adult()).toList();
        if (adults.isEmpty()) return;
        var a=adults.get(ModRandom.world(level).nextInt(adults.size()));
        Performances.play(a, "anger.quarrel_mine", Facts.of("mine"));
        a.mind().feeling().begin(EmotionCourse.Kind.RAGE,.3f,null,a.blockPosition());
        var others=alive.stream().filter(y -> y!=a).toList();
        if (others.isEmpty()) return;
        var b=others.get(ModRandom.world(level).nextInt(others.size()));
        if (b.family().adult()) { Performances.play(b, "anger.quarrel_mine", Facts.of("mine")); b.mind().feeling().begin(EmotionCourse.Kind.RAGE,.3f,null,b.blockPosition()); }
        relations.relate(a.getUUID(),b.getUUID(),-6); relations.relate(b.getUUID(),a.getUUID(),-6); // [original]
    }
    private static void stage(ServerLevel level,Claim claim,Stage next){
        Stage previous=claim.stage;int elapsed=claim.stageTicks;
        claim.stage(next);
        if(previous!=next)GameplayLog.worldLimited(level,"home-claim","stage."+claim.id+"."+next,200,
                "stage claim={} {} -> {} previousTicks={} site={} player={} members={} foodInside={}",
                claim.id,previous,next,elapsed,claim.site,claim.player,claim.members,claim.foodInside);
    }
    private static void finish(ServerLevel level, HomeClaimData data, Claim c, List<YukkuriEntity> alive, String result) {
        cancelSettle(level,c);
        long region=result.equals("driven_off") || c.result.equals("driven_off") ? 3L*YukkuriConfig.HOME_CLAIM_REGION_COOLDOWN.get() : YukkuriConfig.HOME_CLAIM_REGION_COOLDOWN.get();
        data.end(c,result,level.getGameTime(),MEMBER_COOLDOWN,region);
        for (var y:alive) y.getNavigation().stop();
    }

    // --- enclosure (L16) --------------------------------------------------------------------------------------
    private static boolean walkable(YukkuriEntity probe, BlockPos pos) {
        if (probe.life().dryStand(pos)) return true;
        var level=probe.level(); // Tilled soil is not a sturdy face but can be walked over.
        return level.hasChunkAt(pos) && level.getBlockState(pos.below()).is(Blocks.FARMLAND) && level.getFluidState(pos).isEmpty()
                && level.getBlockState(pos).getCollisionShape(level,pos).isEmpty() && level.getBlockState(pos.above()).getCollisionShape(level,pos.above()).isEmpty();
    }
    /** Bounded BFS over standable cells (step <= 1): enclosed when it exhausts within 512 cells and radius 15. */
    private static Enclosure enclosure(YukkuriEntity probe, BlockPos start) {
        if (!walkable(probe,start)) return null;
        var level=probe.level(); Deque<BlockPos> queue=new ArrayDeque<>(); Set<Long> seen=new HashSet<>();
        queue.add(start); seen.add(start.asLong());
        int minX=start.getX(), minY=start.getY(), minZ=start.getZ(), maxX=minX, maxY=minY, maxZ=minZ; boolean food=false;
        while (!queue.isEmpty()) {
            BlockPos p=queue.poll();
            minX=Math.min(minX,p.getX()); minY=Math.min(minY,p.getY()); minZ=Math.min(minZ,p.getZ());
            maxX=Math.max(maxX,p.getX()); maxY=Math.max(maxY,p.getY()); maxZ=Math.max(maxZ,p.getZ());
            if (!food && !food(probe,level.getBlockState(p)).isEmpty()) food=true;
            for (Direction direction:Direction.Plane.HORIZONTAL) for (int dy=-1;dy<=1;dy++) {
                BlockPos n=p.relative(direction).offset(0,dy,0);
                if (seen.contains(n.asLong()) || !walkable(probe,n)) continue;
                if (Math.abs(n.getX()-start.getX())>15 || Math.abs(n.getZ()-start.getZ())>15) return null;
                seen.add(n.asLong());
                if (seen.size()>512) return null;
                queue.add(n);
            }
        }
        return new Enclosure(minX,minY,minZ,maxX,maxY,maxZ,food);
    }

    // --- food -------------------------------------------------------------------------------------------------
    private static ItemStack food(YukkuriEntity y, BlockState state) {
        ItemStack stack=ItemStack.EMPTY; var block=state.getBlock();
        if (block==Blocks.SHORT_GRASS) stack=new ItemStack(Items.SHORT_GRASS);
        else if (block==Blocks.WHEAT) stack=new ItemStack(Items.WHEAT);
        else if (block==Blocks.CARROTS) stack=new ItemStack(Items.CARROT);
        else if (block==Blocks.POTATOES) stack=new ItemStack(Items.POTATO);
        else if (block==Blocks.BEETROOTS) stack=new ItemStack(Items.BEETROOT);
        return !stack.isEmpty() && y.life().acceptsFood(stack) ? stack : ItemStack.EMPTY;
    }
    /** A hungry member's nearest edible crop of the claimed field (inside the pen when walled in), or null. */
    public static BlockPos findCrop(YukkuriEntity y, Claim c) {
        if (!y.life().canEat() || !EventHooks.canEntityGrief((ServerLevel)y.level(),y)) return null;
        var level=(ServerLevel)y.level(); BlockPos site=c.site.pos(); BlockPos best=null; double score=Double.MAX_VALUE;
        for (BlockPos p:BlockPos.betweenClosed(site.offset(-8,-3,-8),site.offset(8,3,8))) {
            if (!level.hasChunkAt(p)) continue;
            if (c.hasBox && (p.getX()<c.minX||p.getX()>c.maxX||p.getY()<c.minY-1||p.getY()>c.maxY+1||p.getZ()<c.minZ||p.getZ()>c.maxZ)) continue;
            var state=level.getBlockState(p);
            if (!(state.getBlock() instanceof CropBlock crop) || !Grazing.cropAt(y,p)) continue;
            double d=y.distanceToSqr(Vec3.atBottomCenterOf(p))+(crop.isMaxAge(state)?0:100);
            if (d<score) { best=p.immutable(); score=d; }
        }
        return best!=null && y.life().reachable(best,false) ? best : null;
    }

    // --- movement (used by HomeClaimGoal) ---------------------------------------------------------------------
    public static boolean mayAct(YukkuriEntity y) {
        if (declaring(y)) return false;
        if (!decisionReady(y) || !Participation.snapshot(y).physicalBase(false, false, false) || y.life().mealTicks() != 0) return false;
        var life=y.life(); // Only hunger may be answered here; other urgent needs go back to their own goals.
        return !life.hasUrgentNeed() || life.nutrition()<30 && life.energy()>=25 && life.wetness()<=40 && !y.isOnFire();
    }
    public static boolean away(YukkuriEntity y, Claim c, boolean homing) {
        double d=y.distanceToSqr(Vec3.atBottomCenterOf(c.site.pos()));
        if (c.stage==Stage.RETREAT) return c.retreat!=null && d<256;
        if(c.stage!=Stage.GATHER)return d>(homing?16:36);
        if(houseOccupation(y.level(),c))return !insideClaimedHouse(y,c);
        return !arrived(y,c);
    }
    private static boolean houseOccupation(Level level,Claim c) {
        return c.occupation && !(level.getBlockEntity(c.site.pos()) instanceof CareBlockEntity);
    }
    private static boolean insideClaimedHouse(YukkuriEntity y, Claim c) {
        var site=Vec3.atBottomCenterOf(c.site.pos());
        return y.distanceToSqr(site)<=9 && indoors(y,y.blockPosition()) && visible(y,site.add(0,.25,0));
    }
    private static Vec3 stand(YukkuriEntity y,Claim c) {
        if(c.occupation&&y.level().getBlockEntity(c.site.pos()) instanceof CareBlockEntity bed)
            return NestDoorway.stand(y,bed);
        return Vec3.atBottomCenterOf(c.site.pos());
    }
    public static boolean reachable(YukkuriEntity y,Claim c) {
        var stand=stand(y,c);
        return stand!=null&&(c.occupation?SurfaceApproach.canApproach(y,stand):y.life().reachable(c.site.pos(),false));
    }
    /** The way back can be started: a retreat always, else a reachable site whose last failed walk saw other stand, start or occupants. */
    public static boolean walkable(YukkuriEntity y,Claim c,GoTo.Travel travel) {
        if(c.stage==Stage.RETREAT) return true;
        var at=stand(y,c);
        return at!=null && reachable(y,c) && travel.admits(y,at);
    }
    private static boolean arrived(YukkuriEntity y,Claim c) {
        var at=stand(y,c);
        return at!=null&&y.distanceToSqr(at)<= (c.occupation?.36:1) && reachable(y,c);
    }
    /** One tick of the way back to the claim; true while it can still be walked (a failed route ends the walk, the goal then yields). */
    public static boolean step(YukkuriEntity y, Claim c, GoTo.Travel travel) {
        if (c.stage==Stage.RETREAT) { if (c.retreat!=null) retreatStep(y,c); return true; }
        var at=stand(y,c);
        if(at==null)return false;
        var result=travel.tick("home_claim_return",y,at,1.0,()->!away(y,c,true));
        return result==IntentRunner.Result.RUNNING||result==IntentRunner.Result.DONE;
    }
    /** The pathfinder only plans short hops, so flee toward the far anchor ten blocks at a time. */
    private static void retreatStep(YukkuriEntity y, Claim c) {
        if (y.reactingTo("driven_curse")) {
            SurfaceApproach.stopWalking(y);
            return;
        }
        if (!y.getNavigation().isDone() && y.tickCount%40!=0) return;
        var site = Vec3.atBottomCenterOf(c.site.pos());
        var anchor = Vec3.atBottomCenterOf(c.retreat.pos());
        var actor = y.status().reactions().threat().evidence();
        var danger = actor == null ? site.subtract(anchor.subtract(site).normalize()) : actor.at();
        y.status().reactions().threat().flight().retreatToward(danger, anchor);
    }

    // --- responses --------------------------------------------------------------------------------------------
    private static boolean responsive(Claim c) { return c!=null && c.active() && c.stage!=Stage.RETREAT; }
    private static Claim responsiveClaim(YukkuriEntity e) {
        if (!(e.level() instanceof ServerLevel level)) return null;
        return HomeClaimData.get(level).forMember(e.getUUID(),claim -> claim.site.dimension().equals(level.dimension()) && responsive(claim));
    }
    /** A player hit a claimant (called from {@code YukkuriEntity.hurt}). */
    public static void attacked(YukkuriEntity e, Player player) {
        e.homeTerritory().offended(player);
        if (e.status().reactions().threat().fightingBack()) return; // it holds its home and fights; a later flee/freeze/plea hit drives it off
        Claim c=responsiveClaim(e);
        if (responsive(c)) driveOff((ServerLevel)e.level(),c,player,e);
    }
    /** A committed lift, basket transfer or close charge can end an occupation. */
    public static boolean displaced(YukkuriEntity e, Player player) {
        Claim claim=responsiveClaim(e);
        return claim!=null&&claim.occupation&&driveOff((ServerLevel)e.level(),claim,player,null);
    }
    /** The existing "decline event" operation on a claimant: the player asks them to leave. */
    public static boolean canDecline(YukkuriEntity e) { return responsive(responsiveClaim(e)); }
    public static boolean declined(YukkuriEntity e, Player player) {
        Claim c=responsiveClaim(e);
        return responsive(c) && driveOff((ServerLevel)e.level(),c,player,null);
    }
    private static Claim nestOccupation(YukkuriEntity e) {
        if (Custody.view(e).owner() != null) return null;
        Claim claim = responsiveClaim(e);
        return claim != null && claim.occupation && claim.stage == Stage.HOLD && claim.site.equals(e.life().home())
                && e.level().getBlockState(claim.site.pos()).getBlock() instanceof PetNestBlock ? claim : null;
    }
    public static BlockPos occupiedNest(YukkuriEntity e) {
        Claim claim = nestOccupation(e);
        return claim == null ? null : claim.site.pos();
    }
    public static boolean driveOff(YukkuriEntity e, HumanNpc resident) {
        Claim claim = nestOccupation(e);
        return claim != null && driveOff((ServerLevel)e.level(), claim, resident, null);
    }
    private static boolean driveOff(ServerLevel level, Claim c, LivingEntity actor, YukkuriEntity hit) {
        cancelSettle(level,c);
        var data=HomeClaimData.get(level); c.result="driven_off";
        if (actor instanceof Player) c.player=actor.getUUID();
        stage(level,c,Stage.RETREAT); data.setDirty();
        double dx=c.site.pos().getX()+.5-actor.getX(), dz=c.site.pos().getZ()+.5-actor.getZ(), len=Math.sqrt(dx*dx+dz*dz);
        if (len<1e-3) { dx=1; dz=0; len=1; }
        c.retreat=GlobalPos.of(level.dimension(),c.site.pos().offset((int)Math.round(dx/len*20),0,(int)Math.round(dz/len*20)));
        for (UUID id:c.members) if (level.getEntity(id) instanceof YukkuriEntity y && y.isAlive()) {
            if(c.occupation&&c.site.equals(y.life().home()))y.life().releaseHome();
            // The way out is its next errand from this moment: a stroll begun meanwhile would walk into its answer.
            y.drive().urgent();
            if (y!=hit) {
                interruptDeclaration(y);
                y.life().personality().confiscated(actor.getUUID());
                var temperament = y.life().personality().temperament();
                var answer = Ousting.answer(temperament);
                String line = ReactionSpeech.ousted(answer, false);
                if (answer != Answer.CURSE) y.mind().felt(EmotionEvent.FRIGHTENED);
                // Being driven out supersedes a passive human-watch stare from meeting the visitor.
                y.releasePerformance("fear.human_watch");
                switch (answer) {
                    case CURSE -> {
                        if (Performances.play(y, "anger.curse_stamp", Facts.of(line).whenSpoken(
                                spoken -> GameplayLog.event(y, "home-claim", "curse stamp spoken={}", spoken)))
                                && !y.isPanicking()) SurfaceApproach.halt(y);
                    }
                    case FAREWELL -> {
                        if (Performances.play(y, "sad.home_farewell", Facts.of(""))) y.speakCue(line);
                    }
                    case SHRUG -> Performances.play(y, "anger.ousted_shrug", Facts.of(""));
                }
                y.mind().feeling().wronged(actor.getUUID(), .5f, c.site.pos());
                GameplayLog.event(y, "home-claim", "driven off member={} answer={} temper={}", id, answer, Ousting.temper(temperament));
            }
        }
        return true;
    }
    /** A claimant was adopted by {@code player}: the rest of the family follows when they also qualify. */
    public static void adopted(YukkuriEntity e, Player player) {
        Claim c=responsiveClaim(e);
        if (!responsive(c)) return;
        var level=(ServerLevel)e.level(); List<YukkuriEntity> others=new ArrayList<>();
        for (UUID id:c.members) if (!id.equals(e.getUUID()) && level.getEntity(id) instanceof YukkuriEntity y && y.isAlive()) others.add(y);
        finish(level,HomeClaimData.get(level),c,others,"adopted");
        for (var y:others) WildEvents.adopt(y,player);
    }

    // --- observation and admin --------------------------------------------------------------------------------
    public static Component page(YukkuriEntity e) {
        Claim c=of(e);
        if (c==null) return null;
        return Component.translatable("notebook.mcyukkuri.home_claim",Component.translatable("home_claim.mcyukkuri.stage."+c.stage.name().toLowerCase(Locale.ROOT)),
                c.site.pos().toShortString(),c.members.size(),c.holdTicks/20);
    }
    public static List<Component> status(ServerLevel level) {
        List<Component> lines=new ArrayList<>();
        for (Claim c:HomeClaimData.get(level).active())
            lines.add(Component.translatable("commands.mcyukkuri.homeclaim.entry",c.site.dimension().location().toString(),c.site.pos().toShortString(),
                    Component.translatable("home_claim.mcyukkuri.stage."+c.stage.name().toLowerCase(Locale.ROOT)),c.members.size(),c.holdTicks/20));
        return lines;
    }
    private HomeClaim() {}
}
