package io.github.longshou.mcyukkuri.pose;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * What the soft body of one in labour does under a press ({@link BirthWay}), in the frame of her root bone and on whatever lies on it:
 * drawn together above, bulging low in front, and the skin round the opening giving to what pushes from inside. In lengths of the
 * standard body, stretched to this one as its belly is.
 */
public final class SoftSkin {
    /** {@code draw} is a share, {@code low} and {@code give} are lengths, {@code y} is the height of the opening. */
    public record Press(float draw,float low,float give,float y){}
    private final Press press;
    private final float wide,tall,front;
    private final Matrix4f root=new Matrix4f(),back=new Matrix4f();
    private final Vector3f p=new Vector3f(),a=new Vector3f(),b=new Vector3f(),c=new Vector3f();

    public SoftSkin(Belly body,Press press){this.press=press;wide=body.wide();tall=body.tall();front=body.ahead();}
    /** The pose of her root bone this frame. */
    public SoftSkin on(Matrix4f pose){root.set(pose);pose.invert(back);return this;}

    /** A point in the frame of the root bone. */
    public void straight(Vector3f v){
        float x=v.x/wide,y=v.y/tall,z=v.z/front,u=(y-8)/3.2f,w=(y-2.2f)/2.6f,k=1-press.draw*(float)Math.exp(-u*u),m=(float)Math.exp(-w*w),ahead=Clips.smooth(-z/6);
        x*=k*(1+.045f*press.low*m);z=.5f+(z-.5f)*k-press.low*m*ahead;
        float across=x/1.8f,over=(y-press.y)/1.5f;z-=press.give*(float)Math.exp(-across*across-over*over)*Clips.smooth((-z-3)/3);
        v.set(x*wide,v.y,z*front);
    }
    /** A posed point. */
    public void posed(Vector3f v){back.transformPosition(v);straight(v);root.transformPosition(v);}
    /** A posed point with its light, which follows the surface this makes. */
    public void posed(Vector3f v,Vector3f light){
        final float e=.01f;p.set(v);posed(v);
        posed(a.set(p).add(e,0,0));posed(b.set(p).add(0,e,0));posed(c.set(p).add(0,0,e));a.sub(v);b.sub(v);c.sub(v);
        // The cofactors of the three edges.
        float x=light.x,y=light.y,z=light.z;
        light.set((b.y*c.z-b.z*c.y)*x+(c.y*a.z-c.z*a.y)*y+(a.y*b.z-a.z*b.y)*z,
                (b.z*c.x-b.x*c.z)*x+(c.z*a.x-c.x*a.z)*y+(a.z*b.x-a.x*b.z)*z,
                (b.x*c.y-b.y*c.x)*x+(c.x*a.y-c.y*a.x)*y+(a.x*b.y-a.y*b.x)*z).normalize();
    }
}
