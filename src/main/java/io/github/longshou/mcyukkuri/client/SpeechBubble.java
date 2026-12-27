package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SceneLabel;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.FormattedCharSequence;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;

/** Depth-tested billboard with its own panel, wrapping and lifetime; a faint see-through pass keeps it readable behind blocks. */
public final class SpeechBubble {
    private static final int MAX_LAYOUTS=128,LINE_WIDTH=150;
    private static final Map<String,Layout> LAYOUTS=new LinkedHashMap<>(MAX_LAYOUTS,.75f,true){
        @Override
        protected boolean removeEldestEntry(Map.Entry<String,Layout> eldest){return size()>MAX_LAYOUTS;}
    };
    /** Language and font data can change with a client resource reload. */
    public static final ResourceManagerReloadListener RELOAD=resources->clearLayouts();

    public static void render(YukkuriView entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        var mc = Minecraft.getInstance();
        double left = entity.speechEnd() - entity.level().getGameTime() - partialTick;
        if (mc.options.hideGui || mc.player == null || !entity.isAlive() || entity.isInvisible()
                || EcologyAudio.songHidden(entity, mc.player) || entity.speechMuffled()
                || entity.getDialogueKey().isEmpty() || left <= 0 || mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(entity.position()) > 256) return;
        Layout layout=layout(mc.font,entity);
        int count=layout.count;
        if (count == 0) return;
        int width=layout.width;
        float alpha = (float)Math.min(1, left / 10.0);
        if (alpha < .08f) return;
        PlaytestMarkClient.observeBubble(entity, entity.getDialogueKey(), layout.text, layout.totalLines);
        float bottom = -7, top = bottom - count * (mc.font.lineHeight + 2) - 6;
        pose.pushPose();
        double modelTop = entity.profile().houseBody() ? .35 : entity.getVariant().assetId().endsWith("marisa") ? 1.25 : .87;
        double height = Math.max(entity.getBbHeight(), modelTop * entity.growthScale() * entity.getScale());
        pose.translate(0, height + .25 + (entity.hasCustomName() ? .28 : 0), 0);
        pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(.018f, -.018f, .018f);
        Matrix4f matrix = pose.last().pose();
        Matrix4f panelMatrix = new Matrix4f(matrix);
        int border = ((int)(alpha * 235) << 24) | 0x514536;
        int fill = ((int)(alpha * 245) << 24) | 0xfff8df;
        // A name tag is drawn twice: a faint see-through pass under the normal one, so a block in front or
        // overhead leaves the ghost readable. The buffer source draws its one shared buffer in request order,
        // so asking for the solid panel after the ghost text keeps the open view unchanged.
        panel(buffers.getBuffer(RenderType.textBackgroundSeeThrough()), matrix, width, top, bottom,
            fade(border), fade(fill), light);
        pose.translate(0, 0, .03);
        int textColor = ((int)(alpha * 255) << 24) | 0x30271d;
        int ghostText = fade(textColor);
        for (int i=0; i<count; i++) {
            FormattedCharSequence line=layout.lines.get(i);
            mc.font.drawInBatch(line, -layout.widths[i]/2f,
                top+4+i*(mc.font.lineHeight+2), ghostText, false, pose.last().pose(), buffers, Font.DisplayMode.SEE_THROUGH, 0, light);
        }
        panel(buffers.getBuffer(RenderType.textBackground()), panelMatrix, width, top, bottom, border, fill, light);
        for (int i=0; i<count; i++) {
            FormattedCharSequence line=layout.lines.get(i);
            mc.font.drawInBatch(line, -layout.widths[i]/2f,
                top+4+i*(mc.font.lineHeight+2), textColor, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, light);
        }
        pose.popPose();
    }

    /** The see-through pass keeps this share of the normal alpha, the faint ghost MomentEmote leaves under a roof. */
    private static int fade(int argb) {
        return (((argb >>> 24) * 64 / 255) << 24) | (argb & 0xFFFFFF);
    }

    /** Bubble panel and its tapered pointer, drawn the same way for both passes. */
    private static void panel(VertexConsumer out, Matrix4f matrix, float width, float top, float bottom, int border, int fill, int light) {
        quad(out, matrix, -width/2f-6, top, width/2f+6, bottom, 0, border, light);
        quad(out, matrix, -width/2f-5, top+1, width/2f+5, bottom-1, .01f, fill, light);
        for (int i=0; i<4; i++) quad(out, matrix, -4+i, bottom+i, 4-i, bottom+i+1, 0, border, light);
        for (int i=0; i<3; i++) quad(out, matrix, -3+i, bottom-1+i, 3-i, bottom+i, .01f, fill, light);
    }

    private static Layout layout(Font font,YukkuriView entity){
        String dialogueKey=entity.getDialogueKey();
        Language language=Language.getInstance();
        String raw=language.getOrDefault(dialogueKey);
        boolean baby=entity.lifeStage()==FamilyLife.Stage.BABY.ordinal();
        String lang=Minecraft.getInstance().getLanguageManager().getSelected();
        boolean chinese=lang.startsWith("zh");
        boolean deibu=entity.getVariant()==YukkuriVariant.REIMU&&(entity.subspeciesFlags()&SubspeciesLife.DEIBU_FLAG)!=0;
        String text=raw;
        if(chinese && baby)text=text.replace("先生","先森");
        if(raw.contains("{mister}"))text=text.replace("{mister}",baby?"先森":"先生");
        String deibuSelf=deibu?Component.translatable("dialogue.self.mcyukkuri.reimu_deibu").getString():"";
        if(raw.contains("{self}"))text=text.replace("{self}",selfName(entity,chinese,deibu,deibuSelf));
        text=NativeDialogue.replaceDeibuSelf(text,deibu,lang,deibuSelf);
        String cacheKey=raw.equals(text)?dialogueKey:dialogueKey+'\u0000'+text;
        synchronized(LAYOUTS){
            Layout cached=LAYOUTS.get(cacheKey);
            if(cached!=null&&cached.language==language&&cached.font==font)return cached;
            List<FormattedCharSequence> lines=font.split(Component.literal(text),LINE_WIDTH);
            int totalLines=lines.size(),count=Math.min(4,totalLines),width=24;
            int[] widths=new int[count];
            for(int i=0;i<count;i++){widths[i]=font.width(lines.get(i));width=Math.max(width,widths[i]);}
            Layout layout=new Layout(List.copyOf(lines.subList(0,count)),widths,count,width,totalLines,text,language,font);
            LAYOUTS.put(cacheKey,layout);
            return layout;
        }
    }

    /** The bare name a shared line calls itself: fat Reimu uses 灵胖 until thin again; else player-given name, small 窝, or species. */
    private static String selfName(YukkuriView entity,boolean chinese,boolean deibu,String deibuSelf){
        return NativeDialogue.selfName(deibu,SceneLabel.selfName(entity.getCustomName()),!entity.adult(),chinese,
                deibuSelf,
                Component.translatable("dialogue.self.mcyukkuri.small").getString(),
                Component.translatable("dialogue.self.mcyukkuri."+entity.getVariant().dialogueSpecies()).getString());
    }

    private static void clearLayouts(){
        synchronized(LAYOUTS){LAYOUTS.clear();}
    }

    private record Layout(List<FormattedCharSequence> lines,int[] widths,int count,int width,int totalLines,String text,Language language,Font font){}

    private static void quad(VertexConsumer out, Matrix4f matrix, float x0, float y0, float x1, float y1, float z, int color, int light) {
        out.addVertex(matrix, x0, y0, z).setColor(color).setLight(light);
        out.addVertex(matrix, x0, y1, z).setColor(color).setLight(light);
        out.addVertex(matrix, x1, y1, z).setColor(color).setLight(light);
        out.addVertex(matrix, x1, y0, z).setColor(color).setLight(light);
    }
    private SpeechBubble() {}
}
