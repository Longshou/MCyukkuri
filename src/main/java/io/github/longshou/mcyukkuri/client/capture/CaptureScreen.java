package io.github.longshou.mcyukkuri.client.capture;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.interaction.CareMenu;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.interaction.PetMenu;
import io.github.longshou.mcyukkuri.pet.exam.ExamMenu;
import io.github.longshou.mcyukkuri.shop.KeeperMenu;
import io.github.longshou.mcyukkuri.shop.ShopMenu;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Opens real menus in the isolated integrated server owned by the recorder. */
final class CaptureScreen {
    private static final int OPEN_TICK = 52;
    private static final int HOVER_TICK = 70;
    private static final int PRESS_TICK = 70, RELEASE_TICK = 92;
    private final String kind;
    private final String selector;
    private final Double magnifierDistance;
    private CompletableFuture<Integer> target;
    private boolean startedUse;
    private boolean hover;
    private int inspectionStep;
    private MagnifierFrame magnifierFrame;

    record MagnifierFrame(double fov, double distance, boolean useKey, boolean usingItem) {}

    CaptureScreen(String kind, String selector, Double magnifierDistance) {
        this.kind = kind;
        this.selector = selector;
        this.magnifierDistance = magnifierDistance;
    }

    private int open(ServerPlayer player) {
        try {
            var source = player.createCommandSourceStack().withPermission(4);
            var actor = new EntitySelectorParser(new StringReader(selector), true).parse().findSingleEntity(source);
            double offset = kind.equals("magnifier") ? 4.25 : actor instanceof YukkuriEntity ? 1.35 : 0;
            if (magnifierDistance == null) player.teleportTo(actor.getX() + offset, actor.getY(), actor.getZ());
            else {
                // Front-quarter view, away from the other actors lined up to the east.
                player.teleportTo(actor.getX() - 0.6 * magnifierDistance, actor.getY(), actor.getZ() + 0.8 * magnifierDistance);
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            switch (kind) {
                case "care" -> {
                    var yukkuri = (YukkuriEntity) actor;
                    InteractionDispatch.openCare(player, yukkuri);
                    LogUtils.getLogger().info(
                            "[capture] care subject={} stage={} carried={} hat={} pregnancy={}/{}",
                            yukkuri.getVariant(), yukkuri.family().stageId(), yukkuri.isPassenger(),
                            yukkuri.hasVisibleAccessory(), yukkuri.liveChildCount(), yukkuri.broodCount());
                }
                case "care_busy" -> {
                    var yukkuri = (YukkuriEntity) actor;
                    if (!InteractionDispatch.perform(player, yukkuri, CareAction.LAY_DOWN)) {
                        throw new IllegalStateException("Could not start the care capture operation on " + selector);
                    }
                    InteractionDispatch.openCare(player, yukkuri);
                }
                case "cutter" -> {
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
                    InteractionDispatch.openCutter(player, (YukkuriEntity) actor);
                }
                case "window_status", "window_inspect", "window_give_up" -> PetMenu.open(player, (YukkuriEntity) actor, PetMenu.Page.STATUS, false);
                case "window_skills" -> PetMenu.open(player, (YukkuriEntity) actor, PetMenu.Page.SKILLS, false);
                case "window_rules" -> PetMenu.open(player, (YukkuriEntity) actor, PetMenu.Page.RULES, false);
                case "window_family" -> PetMenu.open(player, (YukkuriEntity) actor, PetMenu.Page.FAMILY, false);
                case "shop" -> ShopMenu.open(player, (HumanNpc) actor);
                case "exam" -> ExamMenu.open(player, (HumanNpc) actor);
                case "keeper" -> KeeperMenu.open(player, (HumanNpc) actor);
                case "magnifier" -> player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SPYGLASS));
                default -> throw new IllegalArgumentException("Unknown capture screen " + kind);
            }
            return actor.getId();
        } catch (CommandSyntaxException error) {
            throw new IllegalArgumentException("Capture selector must find one entity: " + selector, error);
        }
    }

    boolean ready(Minecraft mc, long tick) {
        if (tick < OPEN_TICK) return false;
        if (target == null) {
            mc.getToasts().clear();
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            target = server.submit(() -> open(server.getPlayerList().getPlayer(uuid)));
            return false;
        }
        if (!target.isDone()) return false;
        int id = target.join();
        if (kind.equals("magnifier")) {
            if (mc.player.getMainHandItem().is(Items.SPYGLASS) && mc.level.getEntity(id) != null) {
                int pressTick = magnifierDistance == null ? OPEN_TICK : PRESS_TICK;
                if (!startedUse && tick >= pressTick) {
                    mc.options.keyUse.setDown(true);
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                    startedUse = true;
                }
                if (magnifierDistance != null && tick >= RELEASE_TICK) mc.options.keyUse.setDown(false);
                if (magnifierDistance != null || mc.player.isUsingItem()) return true;
            }
        } else if (mc.screen instanceof AbstractContainerScreen<?> screen && matches(screen)) {
            mc.getToasts().clear();
            int before = inspectionStep;
            if (kind.equals("window_inspect")) exerciseInspection(screen, tick);
            if (kind.equals("window_give_up")) askToGiveUp(screen, tick);
            hover = kind.equals("care") && tick >= HOVER_TICK;
            // Input is dispatched after the frame rendered. The next frame shows its result.
            return inspectionStep == before;
        }
        if (tick > OPEN_TICK + 60) throw new IllegalStateException("Capture did not open " + kind + " on " + selector);
        return false;
    }

    /** The first of the two clicks that give a pet up: the button then asks to be sure. */
    private void askToGiveUp(AbstractContainerScreen<?> screen, long tick) {
        if (inspectionStep > 0 || tick < HOVER_TICK) return;
        var label = Component.translatable("care.mcyukkuri.abandon");
        var button = screen.children().stream().filter(c -> c instanceof AbstractWidget w && w.getMessage().equals(label))
                .map(c -> (AbstractWidget) c).findFirst().orElseThrow(() -> new IllegalStateException("No give-up button in the pet window"));
        screen.mouseClicked(button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0, 0);
        inspectionStep++;
    }

    /** The pet window's model: turned and drawn closer, then put back by a double click. */
    private void exerciseInspection(AbstractContainerScreen<?> screen, long tick) {
        double x = screen.getGuiLeft() + 40, y = screen.getGuiTop() + 70;
        if (inspectionStep == 0 && tick >= 88) {
            if (!screen.mouseClicked(x, y, 0) || !screen.mouseDragged(x + 48, y + 8, 0, 48, 8)
                    || !screen.mouseReleased(x + 48, y + 8, 0) || !screen.mouseScrolled(x, y, 0, 2)) {
                throw new IllegalStateException("The pet window did not handle orbit and zoom input");
            }
        } else if (inspectionStep == 1 && tick >= 114) {
            for (int press = 0; press < 2; press++) {
                screen.mouseClicked(x, y, 0);
                screen.mouseReleased(x, y, 0);
            }
        } else {
            return;
        }
        inspectionStep++;
    }

    private boolean matches(AbstractContainerScreen<?> screen) {
        var menu = screen.getMenu();
        return switch (kind) {
            // The care opener gives a pet its window and a shop's stock its card.
            case "care", "care_busy" -> menu instanceof PetMenu || menu instanceof CareMenu care && !care.cutter();
            case "cutter" -> menu instanceof CareMenu care && care.cutter();
            case "window_status", "window_inspect", "window_skills", "window_rules", "window_family", "window_give_up" -> menu instanceof PetMenu;
            case "shop" -> menu instanceof ShopMenu;
            case "exam" -> menu instanceof ExamMenu;
            case "keeper" -> menu instanceof KeeperMenu;
            default -> false;
        };
    }

    void render(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || !matches(screen)) return;
        int x = -1, y = -1;
        if (hover) {
            for (var child : screen.children()) {
                if (child instanceof AbstractWidget widget && widget.visible && widget.active && widget.getTooltip() != null) {
                    x = widget.getX() + 2;
                    y = widget.getY() + widget.getHeight() / 2;
                    break;
                }
            }
        }
        event.setCanceled(true);
        screen.renderWithTooltip(event.getGuiGraphics(), x, y, event.getPartialTick());
    }

    Vec3 aim(Minecraft mc, Camera camera, float partial) {
        if (!kind.equals("magnifier") || target == null || !target.isDone()) return null;
        var actor = mc.level.getEntity(target.join());
        if (actor == null) return null;
        return actor.getPosition(partial).add(0, actor.getBbHeight() * 0.6, 0).subtract(camera.getPosition());
    }

    void fov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()) return;
        var mc = Minecraft.getInstance();
        Vec3 aim = aim(mc, event.getCamera(), (float) event.getPartialTick());
        if (aim != null) magnifierFrame = new MagnifierFrame(event.getFOV(), aim.length(),
                mc.options.keyUse.isDown(), mc.player.isUsingItem());
    }

    MagnifierFrame magnifierFrame() { return magnifierFrame; }

    void close(Minecraft mc) {
        if (startedUse) mc.options.keyUse.setDown(false);
        if (mc.screen != null) mc.screen.onClose();
        mc.options.hideGui = true;
    }
}
