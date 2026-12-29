package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.headwear.WornSeat;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Matrix4f;
import com.google.gson.JsonArray;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import io.github.longshou.mcyukkuri.pose.check.PoseGeometry;

/** Static triangle props use the same eight-float layout as the authoring exports. */
public final class PropModels {
    public static final ResourceManagerReloadListener RELOAD = PropModels::reload;
    private record Part(String name,int start, int count, int unit, ResourceLocation texture, int red,int green,int blue,boolean translucent,RenderType renderType) {}
    private record BakedHat(int maskGen,float[][] clothByPart,float[] capFloats,int[] capColors,int capCount) {}
    private record Model(float[] vertices, Part[] parts, float[][] bounds,Vec3 socket,Vec3 rootSocket,Map<Integer,AABB> unitBounds,Map<String,WornSeat> anchors,BakedHat[] bakedHats) {}
    private static Map<String, Model> models = Map.of();
    /** Names already reported missing: a prop absent from the pack is logged once, then skipped every frame (export gates keep it from going missing silently). */
    private static final Set<String> MISSING_LOGGED = new HashSet<>();
    private static Map<ResourceLocation,HatDamageFaces.Sampler> propSamplers = Map.of();
    private static final Map<String,ResourceLocation> LOOK_TEXTURES = new HashMap<>();
    private static final int MAX_LOOK_TEXTURES = 256;
    private static final int[][] CAP_TRIANGLES = {{0,1,2},{0,2,3}};
    private static final Vector3f CAP_NORMAL = new Vector3f();
    private static final int FLOATS_PER_CAP = 15;
    private static void reload(ResourceManager resources) {
        Map<String, Model> loaded = new HashMap<>();
        for(String catalog:List.of("index","operations-index","shelters-index","facilities-index","playgrounds-index","consumables-index",
                "predators-index","subspecies-index","rounded-index","family-index","house-ecology-index","body-index","hat-damage-index","junk-index"))
        try (var index = resources.getResourceOrThrow(MCYukkuri.id("yukkuri_props/"+catalog+".json")).openAsReader()) {
            for (var name : JsonParser.parseReader(index).getAsJsonObject().keySet()) {
                try (var reader = resources.getResourceOrThrow(MCYukkuri.id("yukkuri_props/" + name + ".json")).openAsReader()) {
                    var data = JsonParser.parseReader(reader).getAsJsonObject();
                    if(data.get("format").getAsInt()!=1 || data.get("units_per_block").getAsInt()!=16)throw new IllegalArgumentException("Unsupported prop: "+name);
                    var raw = data.getAsJsonArray("vertices");float[] vertices=new float[raw.size()];
                    if(vertices.length%24!=0)throw new IllegalArgumentException("Invalid prop triangles: "+name);
                    for(int i=0;i<vertices.length;i++){vertices[i]=raw.get(i).getAsFloat();if(!Float.isFinite(vertices[i]))throw new IllegalArgumentException("Invalid prop vertex: "+name);}
                    var entries=data.getAsJsonArray("parts");Part[] parts=new Part[entries.size()];
                    for(int i=0;i<parts.length;i++){
                        var entry=entries.get(i).getAsJsonObject();int start=entry.get("start").getAsInt(),count=entry.get("count").getAsInt();
                        if(start<0||count<0||start%3!=0||count%3!=0||start+count>vertices.length/8)throw new IllegalArgumentException("Invalid prop part: "+name);
                        var tint=entry.has("tint")?entry.getAsJsonArray("tint"):null;
                        var texture=entry.has("texture")?ResourceLocation.parse(entry.get("texture").getAsString()):MCYukkuri.id("textures/props/"+name+".png");
                        boolean translucent=entry.has("translucent")&&entry.get("translucent").getAsBoolean();
                        parts[i]=new Part(entry.has("name")?entry.get("name").getAsString():"",start,count,entry.has("unit")?entry.get("unit").getAsInt():0,
                                texture,
                                tint==null?255:tint.get(0).getAsInt(),tint==null?255:tint.get(1).getAsInt(),tint==null?255:tint.get(2).getAsInt(),
                                translucent,translucent?RenderType.entityTranslucent(texture):RenderType.entityCutoutNoCull(texture));
                    }
                    float[][] bounds=new float[3][2];for(int i=0;i<3;i++)for(int j=0;j<2;j++)bounds[i][j]=data.getAsJsonArray("bounds").get(i).getAsJsonArray().get(j).getAsFloat();
                    var socket=data.has("socket")?data.getAsJsonArray("socket"):null;
                    var rootSocket=data.has("root_socket")?data.getAsJsonArray("root_socket"):null;
                    loaded.put(name,new Model(vertices,parts,bounds,socket==null?Vec3.ZERO:
                            new Vec3(socket.get(0).getAsDouble()/16,socket.get(1).getAsDouble()/16,socket.get(2).getAsDouble()/16),rootSocket==null?Vec3.ZERO:
                            new Vec3(rootSocket.get(0).getAsDouble()/16,rootSocket.get(1).getAsDouble()/16,rootSocket.get(2).getAsDouble()/16),
                                    new HashMap<>(),anchors(data),new BakedHat[4]));
                }
            }
        } catch(IOException error){throw new UncheckedIOException(error);}
        models=Map.copyOf(loaded);
        Map<ResourceLocation,HatDamageFaces.Sampler> samplers=new HashMap<>();
        for(String name:List.of("accessory_alice","accessory_chen","accessory_chen_longtail","accessory_chen_roundtail",
                "accessory_flandre","accessory_marisa","accessory_marisa_bean","accessory_marisa_face","accessory_marisa_kotatsu",
                "accessory_marisa_sparse","accessory_marisa_tsumuri","accessory_myon","accessory_myon_redeye","accessory_patchouli",
                "accessory_reimu","accessory_reimu_bean","accessory_reimu_deibu","accessory_reimu_face","accessory_reimu_sparse",
                "accessory_reimu_wasa","accessory_reimu_wasa_deibu","accessory_remilia","accessory_shard","aquatic_basin_hat"))for(var part:loaded.get(name).parts){
            if(samplers.containsKey(part.texture))continue;
            try{samplers.put(part.texture,HatDamageFaces.load(resources,part.texture));}catch(Exception ignored){}
        }
        propSamplers=Map.copyOf(samplers);
        LOOK_TEXTURES.clear();
    }
    private static Map<String,WornSeat> anchors(JsonObject data){
        if(!data.has("anchors"))return Map.of();
        Map<String,WornSeat> out=new HashMap<>();
        for(var entry:data.getAsJsonObject("anchors").entrySet())out.put(entry.getKey(),WornSeat.read(entry.getValue().getAsJsonObject()));
        return Map.copyOf(out);
    }
    public static boolean has(String name){return models.containsKey(name);}
    /** The mesh an accessory breaks into at this damage level, or null for cloth, which is cut open instead (HatDamageFaces). */
    static String broken(String accessory,int level){String name=accessory+"_broken_"+level;return level>0&&has(name)?name:null;}
    /** Open authored prop triangles, transformed to the capture coordinate system; never fill the hull. */
    public static JsonObject captureMesh(String name,int units,Matrix4f transform) {
        var model=models.get(name);var result=new JsonObject();result.addProperty("closed",false);var triangles=new JsonArray();result.add("triangles",triangles);
        for(var part:model.parts)if(part.unit<=units)for(int first=part.start;first<part.start+part.count;first+=3) {
            var t=new JsonArray();for(int c=0;c<3;c++){int i=(first+c)*8;t.add(PoseGeometry.point(transform.transformPosition(new Vector3f(model.vertices[i],model.vertices[i+1],model.vertices[i+2]))));}triangles.add(t);
        }
        return result;
    }
    @FunctionalInterface interface PointSink { void add(Vector3f point); }
    static void collectTriangles(String name, int units, Matrix4f transform, PointSink sink) {
        var model = models.get(name);
        if (model == null) return;
        var pt = new Vector3f();
        for (var part : model.parts) if (part.unit <= units) {
            for (int v = part.start; v < part.start + part.count; v++) {
                int i = v * 8;
                transform.transformPosition(pt.set(model.vertices[i] / 16f, model.vertices[i + 1] / 16f, model.vertices[i + 2] / 16f));
                sink.add(pt);
            }
        }
    }
    /** The prop's named anchor, or null when the prop or anchor is missing. */
    public static WornSeat anchor(String name,String anchor){var model=models.get(name);return model==null?null:model.anchors.get(anchor);}
    public static Vec3 socket(String name){return models.get(name).socket;}
    public static Vec3 rootSocket(String name){return models.get(name).rootSocket;}
    /** Height of the prop in blocks at scale 1. */
    public static float height(String name){var b=models.get(name).bounds;return (b[1][1]-b[1][0])/16;}
    public static float extent(String name){var b=models.get(name).bounds;return Math.max(b[0][1]-b[0][0],Math.max(b[1][1]-b[1][0],b[2][1]-b[2][0]));}
    /** Immutable bounds in block units for exactly the parts drawn by render(name, units, ...).
     * Cached on the loaded model so resource reloads also invalidate these measurements. */
    public static AABB bounds(String name,int units){
        var model=models.get(name);
        return model.unitBounds.computeIfAbsent(units,key->{
            double minX=Double.POSITIVE_INFINITY,minY=minX,minZ=minX;
            double maxX=Double.NEGATIVE_INFINITY,maxY=maxX,maxZ=maxX;
            for(var part:model.parts){
                if(part.unit>key)continue;
                for(int vertex=part.start;vertex<part.start+part.count;vertex++){
                    int offset=vertex*8;double x=model.vertices[offset]/16.0,y=model.vertices[offset+1]/16.0,z=model.vertices[offset+2]/16.0;
                    minX=Math.min(minX,x);maxX=Math.max(maxX,x);
                    minY=Math.min(minY,y);maxY=Math.max(maxY,y);
                    minZ=Math.min(minZ,z);maxZ=Math.max(maxZ,z);
                }
            }
            return Double.isFinite(minX)?new AABB(minX,minY,minZ,maxX,maxY,maxZ):new AABB(0,0,0,0,0,0);
        });
    }
    public static void center(String name,PoseStack pose,boolean floor){var b=models.get(name).bounds;
        pose.translate(-(b[0][0]+b[0][1])/32, floor?-b[1][0]/16:-(b[1][0]+b[1][1])/32, -(b[2][0]+b[2][1])/32);}
    public static void render(String name,int units,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        renderPiece(name,units,pose,buffers,light,overlay,0);
    }
    public static void renderShiftedPart(String name,String part,float dy,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        renderPiece(name,Integer.MAX_VALUE,pose,buffers,light,overlay,0,-1,null,part,dy);
    }
    public static void renderLayers(String name,int mask,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        renderPiece(name,Integer.MAX_VALUE,pose,buffers,light,overlay,0,mask);
    }
    /** Full prop, square-cell damage exactly like the worn hat (client/HatDamageFaces). {@code piece} is unused. */
    public static void renderHat(String name,int level,int piece,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        Model model=models.get(name);if(model==null)return;
        String broken=broken(name,level);
        if(level<=0||broken!=null){render(broken==null?name:broken,8,pose,buffers,light,overlay);return;}
        var baked=bakedHat(model,level);
        var transform=pose.last();
        var poseMat=transform.pose();
        for(int partIndex=0;partIndex<model.parts.length;partIndex++){
            float[] cloth=baked.clothByPart[partIndex];
            if(cloth.length==0)continue;
            var part=model.parts[partIndex];
            var consumer=buffers.getBuffer(part.renderType);
            for(int i=0;i<cloth.length;i+=8){
                consumer.addVertex(poseMat,cloth[i],cloth[i+1],cloth[i+2]).setColor(part.red,part.green,part.blue,255)
                        .setUv(cloth[i+3],cloth[i+4]).setOverlay(overlay).setLight(light)
                        .setNormal(transform,cloth[i+5],cloth[i+6],cloth[i+7]);
            }
        }
        // All cloth parts must finish before caps take their own texture's buffer.
        if(baked.capCount==0)return;
        var caps=buffers.getBuffer(RenderType.entityCutoutNoCull(HatDamageFaces.INNER_TEXTURE));
        var normalMatrix=transform.normal();
        float[] cf=baked.capFloats;int[] cc=baked.capColors;
        for(int c=0;c<baked.capCount;c++){
            int f=c*FLOATS_PER_CAP,color=cc[c];
            normalMatrix.transform(CAP_NORMAL.set(cf[f+12],cf[f+13],cf[f+14])).normalize();
            int r=color>>16&255,g=color>>8&255,b=color&255;
            for(int[] tri:CAP_TRIANGLES)for(int corner=0;corner<4;corner++){
                int k=f+tri[Math.min(corner,2)]*3;
                caps.addVertex(poseMat,cf[k],cf[k+1],cf[k+2]).setColor(r,g,b,255)
                        .setUv(.5f,.5f).setOverlay(overlay).setLight(light).setNormal(CAP_NORMAL.x,CAP_NORMAL.y,CAP_NORMAL.z);
            }
        }
    }
    private static BakedHat bakedHat(Model model,int level){
        int slot=Math.min(level,3),gen=HatDamageMask.generation();
        var cached=model.bakedHats[slot];
        if(cached!=null&&cached.maskGen==gen)return cached;
        var v=model.vertices;
        float[] all=HatDamageMask.bounds(v,new int[]{0,v.length/8});
        float[][] clothByPart=new float[model.parts.length][];
        var capFloats=new FloatBuf();var capColors=new IntBuf();
        Vector3f[] corners={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
        Vector3f[] cells={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
        Vector3f normal=new Vector3f(),temp=new Vector3f();
        float[] faceUv=new float[8],cellUv=new float[8];
        var cloth=new FloatBuf();
        for(int partIndex=0;partIndex<model.parts.length;partIndex++){
            var part=model.parts[partIndex];
            var faces=HatDamageFaces.build(v,part.start,part.count,part.name,all,level,propSamplers.get(part.texture));
            cloth.n=0;
            for(var face:faces){
                if(face.original()){
                    for(int first=face.originalStart();first<face.originalStart()+face.originalCount();first+=3){
                        float ax=v[(first+1)*8]-v[first*8],ay=v[(first+1)*8+1]-v[first*8+1],az=v[(first+1)*8+2]-v[first*8+2];
                        float bx=v[(first+2)*8]-v[first*8],by=v[(first+2)*8+1]-v[first*8+1],bz=v[(first+2)*8+2]-v[first*8+2];
                        float nx=ay*bz-az*by,ny=az*bx-ax*bz,nz=ax*by-ay*bx;
                        float len=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);if(len<1e-9f)continue;
                        nx/=len;ny/=len;nz/=len;
                        for(int corner=0;corner<4;corner++){
                            int i=(first+Math.min(corner,2))*8;
                            cloth.add(v[i]/16);cloth.add(v[i+1]/16);cloth.add(v[i+2]/16);
                            cloth.add(v[i+3]);cloth.add(v[i+4]);
                            cloth.add(nx);cloth.add(ny);cloth.add(nz);
                        }
                    }
                    continue;
                }
                int[] c=face.corners();
                for(int k=0;k<4;k++){int i=c[k]*8;corners[k].set(v[i],v[i+1],v[i+2]);faceUv[k*2]=v[i+3];faceUv[k*2+1]=v[i+4];}
                int n=face.n(),m=face.m();
                for(int i=0;i<n;i++)for(int j=0;j<m;j++){
                    int cell=i*m+j;byte code=face.codes()[cell];
                    float u0=i/(float)n,u1=(i+1f)/n,v0=j/(float)m,v1=(j+1f)/m;
                    bilerp(cells[0],corners[0],corners[1],corners[2],corners[3],u0,v0);
                    bilerp(cells[1],corners[0],corners[1],corners[2],corners[3],u1,v0);
                    bilerp(cells[2],corners[0],corners[1],corners[2],corners[3],u1,v1);
                    bilerp(cells[3],corners[0],corners[1],corners[2],corners[3],u0,v1);
                    cellUv[0]=bilerp(faceUv[0],faceUv[2],faceUv[4],faceUv[6],u0,v0);
                    cellUv[1]=bilerp(faceUv[1],faceUv[3],faceUv[5],faceUv[7],u0,v0);
                    cellUv[2]=bilerp(faceUv[0],faceUv[2],faceUv[4],faceUv[6],u1,v0);
                    cellUv[3]=bilerp(faceUv[1],faceUv[3],faceUv[5],faceUv[7],u1,v0);
                    cellUv[4]=bilerp(faceUv[0],faceUv[2],faceUv[4],faceUv[6],u1,v1);
                    cellUv[5]=bilerp(faceUv[1],faceUv[3],faceUv[5],faceUv[7],u1,v1);
                    cellUv[6]=bilerp(faceUv[0],faceUv[2],faceUv[4],faceUv[6],u0,v1);
                    cellUv[7]=bilerp(faceUv[1],faceUv[3],faceUv[5],faceUv[7],u0,v1);
                    normal.set(cells[1]).sub(cells[0]);
                    temp.set(cells[3]).sub(cells[0]);
                    normal.cross(temp);
                    if(normal.lengthSquared()<1.0e-16f)continue;
                    normal.normalize();
                    if(face.flip())normal.negate();
                    if(code==HatDamageMask.HIDDEN){
                        for(int k=0;k<4;k++)cells[k].sub(normal.x*.16f,normal.y*.16f,normal.z*.16f);
                        addCap(capFloats,capColors,cells,normal,face.cap()[cell]);
                    }else if(code==HatDamageMask.EDGE){
                        addCap(capFloats,capColors,cells,normal,face.rim()[cell]);
                    }else{
                        addBakedTriangle(cloth,cells[0],cells[1],cells[2],cellUv,0,1,2,normal);
                        addBakedTriangle(cloth,cells[0],cells[2],cells[3],cellUv,0,2,3,normal);
                    }
                }
            }
            clothByPart[partIndex]=cloth.toArray();
        }
        var built=new BakedHat(gen,clothByPart,capFloats.toArray(),capColors.toArray(),capColors.n);
        model.bakedHats[slot]=built;
        return built;
    }
    private static void addCap(FloatBuf floats,IntBuf colors,Vector3f[] cells,Vector3f normal,int color){
        for(int k=0;k<4;k++){floats.add(cells[k].x/16);floats.add(cells[k].y/16);floats.add(cells[k].z/16);}
        floats.add(normal.x);floats.add(normal.y);floats.add(normal.z);
        colors.add(color);
    }
    private static void addBakedTriangle(FloatBuf cloth,Vector3f a,Vector3f b,Vector3f c,float[] uv,int ia,int ib,int ic,Vector3f n){
        addBakedVertex(cloth,a,uv,ia*2,n);addBakedVertex(cloth,b,uv,ib*2,n);addBakedVertex(cloth,c,uv,ic*2,n);addBakedVertex(cloth,c,uv,ic*2,n);
    }
    private static void addBakedVertex(FloatBuf cloth,Vector3f p,float[] uv,int u,Vector3f n){
        cloth.add(p.x/16);cloth.add(p.y/16);cloth.add(p.z/16);cloth.add(uv[u]);cloth.add(uv[u+1]);cloth.add(n.x);cloth.add(n.y);cloth.add(n.z);
    }
    private static final class FloatBuf{
        float[] data=new float[256];int n;
        void add(float value){if(n==data.length)data=Arrays.copyOf(data,data.length*2);data[n++]=value;}
        float[] toArray(){return n==0?EMPTY_FLOATS:Arrays.copyOf(data,n);}
    }
    private static final class IntBuf{
        int[] data=new int[64];int n;
        void add(int value){if(n==data.length)data=Arrays.copyOf(data,data.length*2);data[n++]=value;}
        int[] toArray(){return n==0?EMPTY_INTS:Arrays.copyOf(data,n);}
    }
    private static final float[] EMPTY_FLOATS=new float[0];
    private static final int[] EMPTY_INTS=new int[0];
    private static float bilerp(float a,float b,float c,float d,float u,float v){return a+(b-a)*u+(d-a)*v+(a-b+c-d)*u*v;}
    private static void bilerp(Vector3f out,Vector3f a,Vector3f b,Vector3f c,Vector3f d,float u,float v){
        out.set(bilerp(a.x,b.x,c.x,d.x,u,v),bilerp(a.y,b.y,c.y,d.y,u,v),bilerp(a.z,b.z,c.z,d.z,u,v));
    }
    /** Ordinary static prop with one extra per-item tint; the shared shard uses this. */
    public static void renderTinted(String name,PoseStack pose,MultiBufferSource buffers,int light,int overlay,int tr,int tg,int tb){
        Model model=models.get(name);if(model==null)return;
        var transform=pose.last();var v=model.vertices;
        for(var part:model.parts){
            int r=part.red*tr/255,g=part.green*tg/255,b=part.blue*tb/255;
            var consumer=buffers.getBuffer(part.renderType);
            for(int first=part.start;first<part.start+part.count;first+=3)for(int corner=0;corner<4;corner++){
                int i=(first+Math.min(corner,2))*8;
                consumer.addVertex(transform.pose(),v[i]/16,v[i+1]/16,v[i+2]/16).setColor(r,g,b,255)
                        .setUv(v[i+3],v[i+4]).setOverlay(overlay).setLight(light).setNormal(transform,v[i+5],v[i+6],v[i+7]);
            }
        }
    }
    private static void renderPiece(String name,int units,PoseStack pose,MultiBufferSource buffers,int light,int overlay,int side){
        renderPiece(name,units,pose,buffers,light,overlay,side,-1);
    }
    /** A geometry-only prop drawn with another prop's texture (the fitted pet-bed shapes take the placed bed's look). */
    public static void renderAs(String name,String look,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        ResourceLocation texture=LOOK_TEXTURES.get(look);
        if(texture==null){
            texture=MCYukkuri.id("textures/props/"+look+".png");
            if(LOOK_TEXTURES.size()<MAX_LOOK_TEXTURES)LOOK_TEXTURES.put(look,texture);
        }
        renderPiece(name,Integer.MAX_VALUE,pose,buffers,light,overlay,0,-1,texture);
    }
    public static void renderPart(String name,String partName,RenderType override,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        Model model=models.get(name);
        if(model==null){if(MISSING_LOGGED.add(name))LogUtils.getLogger().error("[render] Missing prop model, not drawn: {}",name);return;}
        var transform=pose.last();var v=model.vertices;
        for(var part:model.parts){
            if(!part.name.equals(partName))continue;
            var consumer=buffers.getBuffer(override==null?part.renderType:override);
            for(int first=part.start;first<part.start+part.count;first+=3)for(int corner=0;corner<4;corner++){
                int i=(first+Math.min(corner,2))*8;
                consumer.addVertex(transform.pose(),v[i]/16,v[i+1]/16,v[i+2]/16).setColor(part.red,part.green,part.blue,255)
                        .setUv(v[i+3],v[i+4]).setOverlay(overlay).setLight(light).setNormal(transform,v[i+5],v[i+6],v[i+7]);
            }
        }
    }
    private static void renderPiece(String name,int units,PoseStack pose,MultiBufferSource buffers,int light,int overlay,int side,int layers){
        renderPiece(name,units,pose,buffers,light,overlay,side,layers,null);
    }
    private static void renderPiece(String name,int units,PoseStack pose,MultiBufferSource buffers,int light,int overlay,int side,int layers,ResourceLocation look){
        renderPiece(name,units,pose,buffers,light,overlay,side,layers,look,null,0);
    }
    /** Renders a static or damaged hat prop transformed into entity model units and warped through the shared squeeze/collapse deformation. */
    static void renderWarped(String name,int units,int level,Matrix4f crownToModel,PoseStack baseStack,MultiBufferSource buffers,
                             int light,int overlay,SqueezeDeform.State state,SqueezeDeform.Frame frame,boolean collapsed,boolean grounded){
        Model model=models.get(name);
        if(model==null){if(MISSING_LOGGED.add(name))LogUtils.getLogger().error("[render] Missing prop model, not drawn: {}",name);return;}
        String broken=level>0?broken(name,level):null;
        if(broken!=null){model=models.get(broken);if(model==null)return;}
        var transform=baseStack.last();
        var poseMat=transform.pose();
        var a=new Vector3f();var b=new Vector3f();var c=new Vector3f();var d=new Vector3f();
        var e1=new Vector3f();var e2=new Vector3f();var n=new Vector3f();
        float maxEdge=SqueezeDeform.otherSubdivEdge(frame),maxEdgeSq=maxEdge*maxEdge;
        var sa=new Vector3f();var sb=new Vector3f();var sc=new Vector3f();
        if(level>0&&broken==null){
            var baked=bakedHat(model,level);
            for(int partIndex=0;partIndex<model.parts.length;partIndex++){
                float[] cloth=baked.clothByPart[partIndex];
                if(cloth.length==0)continue;
                var part=model.parts[partIndex];
                var consumer=buffers.getBuffer(part.renderType);
                for(int i=0;i<cloth.length;i+=32){
                    crownToModel.transformPosition(a.set(cloth[i]*16f,cloth[i+1]*16f,cloth[i+2]*16f));
                    crownToModel.transformPosition(b.set(cloth[i+8]*16f,cloth[i+9]*16f,cloth[i+10]*16f));
                    crownToModel.transformPosition(c.set(cloth[i+16]*16f,cloth[i+17]*16f,cloth[i+18]*16f));
                    emitWarpedTri(consumer,poseMat,transform,part.red,part.green,part.blue,overlay,light,state,frame,collapsed,grounded,maxEdge,maxEdgeSq,
                            a,b,c,cloth[i+3],cloth[i+4],cloth[i+11],cloth[i+12],cloth[i+19],cloth[i+20],sa,sb,sc,e1,e2,n);
                }
            }
            if(baked.capCount==0)return;
            var caps=buffers.getBuffer(RenderType.entityCutoutNoCull(HatDamageFaces.INNER_TEXTURE));
            float[] cf=baked.capFloats;int[] cc=baked.capColors;
            for(int cap=0;cap<baked.capCount;cap++){
                int f=cap*FLOATS_PER_CAP,color=cc[cap];
                crownToModel.transformPosition(a.set(cf[f]*16f,cf[f+1]*16f,cf[f+2]*16f));
                crownToModel.transformPosition(b.set(cf[f+3]*16f,cf[f+4]*16f,cf[f+5]*16f));
                crownToModel.transformPosition(c.set(cf[f+6]*16f,cf[f+7]*16f,cf[f+8]*16f));
                crownToModel.transformPosition(d.set(cf[f+9]*16f,cf[f+10]*16f,cf[f+11]*16f));
                int r=color>>16&255,g=color>>8&255,bl=color&255;
                for(int[] tri:CAP_TRIANGLES){
                    var p0=switch(tri[0]){case 0->a;case 1->b;case 2->c;default->d;};
                    var p1=switch(tri[1]){case 0->a;case 1->b;case 2->c;default->d;};
                    var p2=switch(tri[2]){case 0->a;case 1->b;case 2->c;default->d;};
                    emitWarpedTri(caps,poseMat,transform,r,g,bl,overlay,light,state,frame,collapsed,grounded,maxEdge,maxEdgeSq,
                            p0,p1,p2,.5f,.5f,.5f,.5f,.5f,.5f,sa,sb,sc,e1,e2,n);
                }
            }
            return;
        }
        var v=model.vertices;
        for(var part:model.parts){
            if(part.unit>units)continue;
            var consumer=buffers.getBuffer(part.renderType);
            for(int first=part.start;first<part.start+part.count;first+=3){
                int i0=first*8,i1=(first+1)*8,i2=(first+2)*8;
                crownToModel.transformPosition(a.set(v[i0],v[i0+1],v[i0+2]));
                crownToModel.transformPosition(b.set(v[i1],v[i1+1],v[i1+2]));
                crownToModel.transformPosition(c.set(v[i2],v[i2+1],v[i2+2]));
                emitWarpedTri(consumer,poseMat,transform,part.red,part.green,part.blue,overlay,light,state,frame,collapsed,grounded,maxEdge,maxEdgeSq,
                        a,b,c,v[i0+3],v[i0+4],v[i1+3],v[i1+4],v[i2+3],v[i2+4],sa,sb,sc,e1,e2,n);
            }
        }
    }
    private static void emitWarpedTri(VertexConsumer consumer,Matrix4f poseMat,PoseStack.Pose transform,int r,int g,int bCol,int overlay,int light,
                                      SqueezeDeform.State state,SqueezeDeform.Frame frame,boolean collapsed,boolean grounded,float maxEdge,float maxEdgeSq,
                                      Vector3f p0,Vector3f p1,Vector3f p2,float u0,float v0,float u1,float v1,float u2,float v2,
                                      Vector3f sa,Vector3f sb,Vector3f sc,Vector3f e1,Vector3f e2,Vector3f n){
        boolean warp=state!=null&&state.active();
        if(p0.distanceSquared(p1)>maxEdgeSq||p1.distanceSquared(p2)>maxEdgeSq||p2.distanceSquared(p0)>maxEdgeSq){
            SqueezeDeform.subdivideByEdge(p0,p1,p2,maxEdge,SqueezeDeform.SUBDIV_MAX_DEPTH,
                    (a0,a1,a2,b0,b1,b2,c0,c1,c2)->{
                        sa.set(p0.x*a0+p1.x*a1+p2.x*a2,p0.y*a0+p1.y*a1+p2.y*a2,p0.z*a0+p1.z*a1+p2.z*a2);
                        sb.set(p0.x*b0+p1.x*b1+p2.x*b2,p0.y*b0+p1.y*b1+p2.y*b2,p0.z*b0+p1.z*b1+p2.z*b2);
                        sc.set(p0.x*c0+p1.x*c1+p2.x*c2,p0.y*c0+p1.y*c1+p2.y*c2,p0.z*c0+p1.z*c1+p2.z*c2);
                        if(warp){state.warp(frame,sa);state.warp(frame,sb);state.warp(frame,sc);}
                        if(collapsed){SqueezeDeform.applyCollapse(frame,sa,grounded);SqueezeDeform.applyCollapse(frame,sb,grounded);SqueezeDeform.applyCollapse(frame,sc,grounded);}
                        e1.set(sb).sub(sa);e2.set(sc).sub(sa);n.set(e1).cross(e2);
                        if(n.lengthSquared()<1e-16f)return;
                        n.normalize();
                        consumer.addVertex(poseMat,sa.x/16f,sa.y/16f,sa.z/16f).setColor(r,g,bCol,255).setUv(u0*a0+u1*a1+u2*a2,v0*a0+v1*a1+v2*a2).setOverlay(overlay).setLight(light).setNormal(transform,n.x,n.y,n.z);
                        consumer.addVertex(poseMat,sb.x/16f,sb.y/16f,sb.z/16f).setColor(r,g,bCol,255).setUv(u0*b0+u1*b1+u2*b2,v0*b0+v1*b1+v2*b2).setOverlay(overlay).setLight(light).setNormal(transform,n.x,n.y,n.z);
                        consumer.addVertex(poseMat,sc.x/16f,sc.y/16f,sc.z/16f).setColor(r,g,bCol,255).setUv(u0*c0+u1*c1+u2*c2,v0*c0+v1*c1+v2*c2).setOverlay(overlay).setLight(light).setNormal(transform,n.x,n.y,n.z);
                        consumer.addVertex(poseMat,sc.x/16f,sc.y/16f,sc.z/16f).setColor(r,g,bCol,255).setUv(u0*c0+u1*c1+u2*c2,v0*c0+v1*c1+v2*c2).setOverlay(overlay).setLight(light).setNormal(transform,n.x,n.y,n.z);
                    });
            return;
        }
        sa.set(p0);sb.set(p1);sc.set(p2);
        if(warp){state.warp(frame,sa);state.warp(frame,sb);state.warp(frame,sc);}
        if(collapsed){SqueezeDeform.applyCollapse(frame,sa,grounded);SqueezeDeform.applyCollapse(frame,sb,grounded);SqueezeDeform.applyCollapse(frame,sc,grounded);}
        e1.set(sb).sub(sa);e2.set(sc).sub(sa);n.set(e1).cross(e2);
        if(n.lengthSquared()<1e-16f)return;
        n.normalize();
        consumer.addVertex(poseMat,sa.x/16f,sa.y/16f,sa.z/16f).setColor(r,g,bCol,255).setUv(u0,v0).setOverlay(overlay).setLight(light).setNormal(transform,n.x,n.y,n.z);
        consumer.addVertex(poseMat,sb.x/16f,sb.y/16f,sb.z/16f).setColor(r,g,bCol,255).setUv(u1,v1).setOverlay(overlay).setLight(light).setNormal(transform,n.x,n.y,n.z);
        consumer.addVertex(poseMat,sc.x/16f,sc.y/16f,sc.z/16f).setColor(r,g,bCol,255).setUv(u2,v2).setOverlay(overlay).setLight(light).setNormal(transform,n.x,n.y,n.z);
        consumer.addVertex(poseMat,sc.x/16f,sc.y/16f,sc.z/16f).setColor(r,g,bCol,255).setUv(u2,v2).setOverlay(overlay).setLight(light).setNormal(transform,n.x,n.y,n.z);
    }
    private static void renderPiece(String name,int units,PoseStack pose,MultiBufferSource buffers,int light,int overlay,int side,int layers,
                                    ResourceLocation look,String shiftedPart,float dy){
        Model model=models.get(name);
        if(model==null){if(MISSING_LOGGED.add(name))LogUtils.getLogger().error("[render] Missing prop model, not drawn: {}",name);return;}
        var transform=pose.last();var v=model.vertices;
        for(var part:model.parts){
            if(part.unit>units || part.unit>0 && (layers & (1 << (part.unit-1)))==0)continue;
            float shift=part.name.equals(shiftedPart)?dy:0;
            var consumer=buffers.getBuffer(look==null?part.renderType:(part.translucent?RenderType.entityTranslucent(look):RenderType.entityCutoutNoCull(look)));
            for(int first=part.start;first<part.start+part.count;first+=3){
                if(side!=0){
                    float center=(v[first*8]+v[(first+1)*8]+v[(first+2)*8])/3;
                    if((center<0?-1:1)!=side)continue;
                }
                for(int corner=0;corner<4;corner++){
                    int i=(first+Math.min(corner,2))*8;
                    consumer.addVertex(transform.pose(),v[i]/16,v[i+1]/16+shift,v[i+2]/16).setColor(part.red,part.green,part.blue,255)
                            .setUv(v[i+3],v[i+4]).setOverlay(overlay).setLight(light).setNormal(transform,v[i+5],v[i+6],v[i+7]);
                }
            }
        }
    }
    private PropModels(){}
}
