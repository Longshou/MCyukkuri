package io.github.longshou.mcyukkuri.pose;

/** What a birth is at each frame of her labour clip (0-139 one child's cycle, 140-239 the lead-in of growing pains) and in the rest after it. */
public final class BirthClock {
    /** Ticks of the lead-in, a strain, the way out, the rest between two children, and of the recovery. */
    public static final int PREPARATION=100,STRAIN=28,EMERGENCE=64,REST=48,CYCLE=STRAIN+EMERGENCE+REST,RECOVERY=160;
    /** All children together take only this much of the belly: any less before the last one is out, and her crying mouth comes down on the opening, which is where the navel is. */
    public static final float TAKEN=.22f;
    /** What is left of the belly in the postpartum rest at first. */
    private static final float LEFT=.22f;

    /** Advance, hold the already visible head during a breath, then finish the second push. */
    public static float progress(float frame){
        float elapsed=frame-STRAIN;
        if(elapsed<=24)return .42f*Clips.smooth(elapsed/24);
        if(elapsed<=36)return .42f;
        return .42f+.58f*Clips.smooth((elapsed-36)/28);
    }
    /** The same two contractions deform the belly, outlet and accessories on both sides. */
    public static float contraction(float frame){
        if(frame>=CYCLE){
            // Three growing pains in the lead-in.
            float span=PREPARATION/3f;int pain=Math.min(2,(int)((frame-CYCLE)/span));
            float phase=(frame-CYCLE-pain*span)/span;
            return (pain==0?.12f:pain==1?.22f:.32f)*(float)Math.pow(Math.sin(phase*Math.PI),2);
        }
        if(frame<STRAIN)return .7f*Clips.smooth(frame/STRAIN);
        float emergence=frame-STRAIN;
        if(emergence<24)return .7f+.3f*(float)Math.sin(emergence/24*Math.PI);
        if(emergence<36)return .7f-.5f*Clips.smooth((emergence-24)/12);
        if(emergence<56)return .2f+.8f*Clips.smooth((emergence-36)/20);
        if(emergence<EMERGENCE)return 1-Clips.smooth((emergence-56)/8);
        return .08f*(float)Math.pow(Math.sin((emergence-EMERGENCE)/REST*Math.PI*2),2);
    }
    /** The belly at term when {@code born} of {@code count} are out and the next one is as far as at this frame. */
    public static float belly(int born,int count,float frame){
        float out=born<count&&frame>STRAIN&&frame<=STRAIN+EMERGENCE?Clips.smooth((progress(frame)-.42f)/.58f):0;
        return 1-TAKEN*(born+out)/count;
    }
    /** The belly so many ticks into the postpartum rest, on from the last birth: it sinks as she breathes out twice in the {@code postpartum} clip. */
    public static float resting(float ticks){
        return LEFT*Math.max(0,1-ticks/RECOVERY)+(1-TAKEN-LEFT)*(1-.55f*Clips.smooth((ticks-6)/20)-.45f*Clips.smooth((ticks-30)/20));
    }
    private BirthClock(){}
}
