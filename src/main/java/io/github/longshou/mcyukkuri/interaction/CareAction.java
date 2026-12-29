package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.item.OperationToolItem.Tool;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Stable action names are the save/protocol vocabulary; each entry has a server-side operation. */
public enum CareAction {
    LIFT(1,0), GRIP(2,0), FLICK(3,0), RUB(6,0), ROLL(7,0), LAY_DOWN(8,0),
    PIN(10,Tool.PIN), PIERCE(12,Tool.AWL), BURN(13,Tool.AWL),
    REMOVE_BADGE(14,0), WRAP_HANG(15,Tool.SLING), HOOK_HANG(16,Tool.HOOK),
    TRIM_HAIR(17,CareAction.SHEARS), CUT_LEFT(18,CareAction.SHEARS), CUT_RIGHT(19,CareAction.SHEARS),
    COLD(21,0), DISLIKE(23,0), SHOW_RUMP(24,0), LIE_COMMAND(25,0),
    TAKE_ACCESSORY(26,0), RELEASE(30,0), CUT_ACCESSORY(31,CareAction.SHEARS),
    VIBRATE(32,Tool.VIBRATOR), ENCLOSE(34,Tool.BOX), CUT_STEM(35,CareAction.SHEARS), BOTTLE_STEM(36,CareAction.SHEARS),
    SING(37,0), EXERCISE(38,0), ADOPT(39,0), ABANDON(40,0), DECLINE_EVENT(41,0),
    /** Stable wire IDs are independent of enum declaration order. "Ask how it is" (docs/FEATURES.md). */
    ASK(44,0), UNWRAP(46,0),
    SHOP_RESERVE(47,CareAction.SHOP), SHOP_BUY(48,CareAction.SHOP), SHOP_ABOUT(49,CareAction.SHOP), SHOP_CANCEL(50,CareAction.SHOP),
    /** Plain owner praise (docs/features/pets-and-shop.md); never costs obedience. */
    PRAISE(51,0),
    /** "Have you been good?" (a probe) and the stern questioning; both answered by the pet's own record (pet/rules/Interrogation). */
    ASK_GOOD(52,0), QUESTION(53,0),
    /** The owner's voice commands (pet/PetCommands): called, follow, stay and nest; "free" lets a follower or a stayer go. Heard at the voice reach, not only at arm's length. */
    CMD_COME(54,0), CMD_FOLLOW(55,0), CMD_STAY(56,0), CMD_NEST(57,0), CMD_FREE(58,0),
    /** Lets a pet waiting under the no-eating-unasked rule take this one portion. */
    ALLOW_EAT(59,0),
    /** Finger pointing at the crosshair's place (pet/PetCommands): requires sight to begin, never heard through walls. */
    CMD_POINT(60,0),
    /** Site-specific shears cuts replacing the old single sterilize action: forehead stalk root and navel birth opening. */
    STERILIZE_STALK(61,CareAction.SHEARS), STERILIZE_BELLY(62,CareAction.SHEARS),
    /** Takes a worn raincoat off the owner's pet and returns the item. */
    REMOVE_RAINCOAT(63,0);

    /** The care wheel's actions are group 0; the shop card's are group SHOP. */
    public static final int SHOP = 3;
    public static final int GROUP_COUNT = 4;
    /** Not a care-menu group: the cuts offered by vanilla shears (the cutter menu). */
    private static final int SHEARS = -2;
    private final int id;
    public final int group;
    public final Tool tool;
    CareAction(int id,int group){this(id,group,null);}
    CareAction(int id,Tool tool){this(id,-1,tool);}
    CareAction(int id,int group,Tool tool){this.id=id;this.group=group;this.tool=tool;}
    public int id(){return id;}
    public static CareAction byId(int id){
        for(var action:values())if(action.id==id)return action;
        return null;
    }
    public String key(){return name().toLowerCase(Locale.ROOT);}
    /** A cut made with the shears in the main hand; each use costs one durability. */
    public boolean shears(){return group==SHEARS;}
    public boolean sterilizes(){return this==STERILIZE_STALK||this==STERILIZE_BELLY;}
    public boolean harmful() {
        return tool != null || shears() || switch (this) {
            case GRIP, FLICK, ROLL, DISLIKE -> true;
            default -> false;
        };
    }

    /** A command given by voice: reaches as far as the voice carries, and only a pet that hears it answers. */
    public boolean command() { return this == CMD_COME || this == CMD_FOLLOW || this == CMD_STAY || this == CMD_NEST || this == CMD_FREE; }
    /** Said aloud, so it may be given from beyond arm's reach (the scold and the stern question as well as the commands). */
    public boolean voice() { return command() || this == COLD || this == QUESTION; }

    public boolean positiveContact() {
        return switch (this) {
            case COLD, QUESTION, ASK, ASK_GOOD, ABANDON, REMOVE_BADGE, TAKE_ACCESSORY, DECLINE_EVENT,
                    CMD_COME, CMD_FOLLOW, CMD_STAY, CMD_NEST, CMD_FREE -> false;
            default -> !harmful() || this == WRAP_HANG || this == VIBRATE;
        };
    }

    public static CareAction forTool(Tool tool){
        for(var action:values())if(action.tool==tool)return action;
        throw new IllegalArgumentException(tool.name());
    }
    int hairParts(){return switch(this){
        case TRIM_HAIR -> 7;
        case CUT_LEFT -> 1;
        case CUT_RIGHT -> 2;
        default -> throw new IllegalStateException(name());
    };}
    public Component title(){return Component.translatable("operation.mcyukkuri."+key());}
    public Component help(){return Component.translatable("operation.mcyukkuri.help."+key());}
}
