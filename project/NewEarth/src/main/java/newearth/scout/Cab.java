package newearth.scout;
import java.io.*;
import net.minecraft.util.math.AxisAlignedBB;
import java.nio.ByteBuffer;
import java.util.zip.GZIPInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.BufferUtils;
import static org.lwjgl.opengl.GL11.*;

public final class Cab extends Render<Rover> {
    private static int contactTexture;
    private final ModelPlayer pilot=new ModelPlayer(0,false);
    private final Headlights beams=new Headlights();
    private static PivotMesh mesh;
    private static Instruments gauges;
    private static boolean failed;
    static final ResourceLocation image=new ResourceLocation("newearth","scout/scout.bin.gz");
    public Cab(RenderManager rm){super(rm);shadowSize=0;}
    @Override protected ResourceLocation getEntityTexture(Rover r){return image;}
    private void head(AbstractClientPlayer p,int skin,float localYaw,float pitch){
        glPushMatrix();
        glTranslated(.413,1.969,1.555);
        glRotatef(-MathHelper.clamp(localYaw,-88,88),0,0,1);
        glRotatef(-90+MathHelper.clamp(pitch,-35,40),1,0,0);
        glBindTexture(GL_TEXTURE_2D,skin);
        glEnable(GL_ALPHA_TEST);glAlphaFunc(GL_GREATER,.1f);
        glEnable(GL_CULL_FACE);glColor4f(.85f,.88f,.95f,1);
        pilot.bipedHead.render(.0445f);
        if(p.isWearing(EnumPlayerModelParts.HAT))pilot.bipedHeadwear.render(.0445f);
        glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);glPopMatrix();
    }
    private static void seat(int i,float tick){
        glTranslated(Pivot.side(i),-Pivot.offset(i,tick),Pivot.sample(Pivot.lift,tick)+(i>=2?.306:0));
        glTranslated(-.413,-2.038,0);
    }
    private static void contactMap(){
        ByteBuffer pixels=BufferUtils.createByteBuffer(64*64*4);
        for(int v=0;v<64;v++)for(int u=0;u<64;u++){
            double a=(u-31.5)/31.5,b=(v-31.5)/31.5,d=a*a+b*b;
            double alpha=Math.max(0,1-d);
            alpha=alpha*alpha*(.46+.39*Math.exp(-5*d));
            pixels.put((byte)10).put((byte)9).put((byte)15).put((byte)(255*alpha));
        }
        pixels.flip();
        contactTexture=glGenTextures();glBindTexture(GL_TEXTURE_2D,contactTexture);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,64,64,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,0x812F);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,0x812F);
    }
    private static double side(int i){return (i%2==0?1:-1)*1.864;}
    private static double axle(int i){return i<2?0:4.125;}
    private static void shade(AxisAlignedBB box,double wx,double wz,double x,double y,double z,
                              double u,double v,double width,double length,double strength){
        glColor4f(1,1,1,(float)strength);
        for(int k=0;k<4;k++){
            double bx=(k==0||k==3?box.minX:box.maxX)-wx,bz=(k<2?box.minZ:box.maxZ)-wz;
            glTexCoord2d(.5+(bx*u+bz*v)/width,.5+(-bx*v+bz*u)/length);
            glVertex3d(x+bx,y+box.maxY+.006,z+bz);
        }
    }
    private static final int RUBBER=0x282933,STEEL=0x606576,CHROME=0xc4c9cc,
        SHELL=0xe1d6c3,HINGE=0x3e414f,AMBER=0xee7923;
    private static final double[] X={-.65,.65,1,1,.58,-.58,-1,-1};
    private static final double[] Z={-1,-1,-.70,.57,1,1,.57,-.70};
    private static final float[] SHADE={.49f,.57f,.70f,.85f,.81f,.69f,.56f,.47f};
    private static void tint(int rgb,float light){
        glColor3f((rgb>>16)*light/255,((rgb>>8)&255)*light/255,(rgb&255)*light/255);
    }
    // Armour plates with clipped corners. The two end profiles can taper and shear.
    private static void plate(double y,double h,double z,double w,double d,double taper,double shift,int rgb){
        double x=w*.5,l=d*.5;
        glBegin(GL_QUADS);
        for(int i=0;i<8;i++){
            int j=(i+1)&7;
            tint(rgb,SHADE[i]);
            glVertex3d(x*X[i],y,z+l*Z[i]);glVertex3d(x*X[j],y,z+l*Z[j]);
            glVertex3d(taper*x*X[j],y+h,z+shift+taper*l*Z[j]);
            glVertex3d(taper*x*X[i],y+h,z+shift+taper*l*Z[i]);
        }
        glEnd();
        for(int i=0;i<2;i++){
            double k=i==0?1:taper;
            glBegin(GL_TRIANGLE_FAN);tint(rgb,i==0?.43f:1);
            for(int j=0;j<8;j++)glVertex3d(k*x*X[j],y+i*h,z+i*shift+k*l*Z[j]);
            glEnd();
        }
    }
    private static void pin(double y,double z,double width,double radius){
        glPushMatrix();glTranslated(0,y,z);glRotatef(90,0,0,1);
        plate(-width/2,width,0,2*radius,2*radius,1,0,HINGE);
        plate(-width/2-.012,width+.024,0,1.26*radius,1.26*radius,1,0,CHROME);
        glPopMatrix();
    }
    private static void gearUnit(double[] foot,float down){
        boolean nose=foot[0]==0;
        double width=foot[1]*2,length=foot[3]-foot[2],mount=foot[5];
        // A trailing parallelogram folds lengthwise, keeping the skid level.
        double rise=mount-.31,run=nose?.33:.43;
        double arm=Math.hypot(rise,run);
        double angle=down*Math.atan2(rise,run);
        double reach=arm*Math.cos(angle),height=arm*Math.sin(angle);
        double bed=rise-height+.46*Math.pow(1-down,3);
        glPushMatrix();
        glTranslated(foot[0],0,(foot[2]+foot[3])/2);
        if(!nose)glRotatef(180,0,1,0);
        // Fixed recess and load-spreading fairing under the pod.
        plate(mount-.105,.19,-run,width*.84,length*.68,1.14,0,HINGE);
        plate(mount-.075,.17,-run,width*.87,length*.64,1.12,0,SHELL);
        glTranslated(0,bed,reach-run);
        // Rubber outsole, chamfered skid and inset saddle.
        plate(.002,.077,0,width*.91,length*.95,1.04,0,RUBBER);
        plate(.079,.048,0,width,length,.97,0,STEEL);
        plate(.127,.078,-.015,width*.97,length*.97,.77,-.05,SHELL);
        plate(.205,.062,-.04,width*.69,length*.58,.87,0,HINGE);
        plate(.205,.019,.29*length,.42*width,.075,.90,0,AMBER);
        pin(.242,0,.51,.105);
        glTranslated(0,.242,0);
        glRotated(Math.toDegrees(angle)-90,1,0,0);
        // Twin dark cheeks surround a sliding steel ram.
        for(int side=-1;side<=1;side+=2){
            glPushMatrix();glTranslated(side*.193,0,0);
            plate(0,arm,0,.106,.175,1.25,0,STEEL);
            plate(arm*.18,arm*.64,.025,.119,.154,1.23,0,SHELL);
            glPopMatrix();
        }
        plate(0,arm*.66,0,.139,.139,1,0,CHROME);
        plate(arm*.50,arm*.50,0,.218,.217,1.08,0,HINGE);
        plate(arm*.47,.06,0,.23,.23,1,0,AMBER);
        pin(arm,0,.53,.117);
        glPopMatrix();
    }
    private static void landingGear(float down){
        if(down<=0)return;
        glDisable(GL_TEXTURE_2D);
        for(double[] foot:Atmosphere.FEET)gearUnit(foot,down);
        glColor4f(1,1,1,1);glEnable(GL_TEXTURE_2D);
    }
    private void contactShadows(Rover r,float pt,float angle,float steer,double x,double y,double z){
        double cx=r.lastTickPosX+(r.posX-r.lastTickPosX)*pt;
        double cy=r.lastTickPosY+(r.posY-r.lastTickPosY)*pt;
        double cz=r.lastTickPosZ+(r.posZ-r.lastTickPosZ)*pt;
        double a=Math.toRadians(angle),c=Math.cos(a),s=Math.sin(a);
        if(contactTexture==0)contactMap();
        glBindTexture(GL_TEXTURE_2D,contactTexture);
        glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
        // A wide, soft chassis shadow instead of the stock circular blob.
        java.util.List<AxisAlignedBB> under=r.world.getCollisionBoxes(null,
                new AxisAlignedBB(cx-3.9,cy-1.6,cz-3.9,cx+3.9,cy+.2,cz+3.9));
        glBegin(GL_QUADS);
        for(AxisAlignedBB box:under){
            double gap=cy-box.maxY;
            if(gap>=-.04&&gap<1.6)
                shade(box,cx,cz,x,y-cy,z,c,s,4.35+2*r.pose(pt)/Pivot.LAST,7.65,(.77-.15*r.pose(pt)/Pivot.LAST)*(1-gap/1.6));
            if(gap>=-.025&&gap<.4&&r.flight.gear(pt)>.7f)for(double[] foot:Atmosphere.FEET){
                double f=.5*(foot[2]+foot[3]);
                double dx=foot[0]*c-f*s,dz=foot[0]*s+f*c;
                shade(box,cx+dx,cz+dz,x+dx,y-cy,z+dz,c,s,foot[1]*3.15,foot[3]-foot[2]+.54,r.flight.gear(pt)*(1-gap/.4));
            }
        }
        glEnd();
        for(int i=0;i<4&&r.pose(pt)<16;i++){
            double dx=side(i)*c-(2.038-axle(i))*s,dz=side(i)*s+(2.038-axle(i))*c;
            double wx=cx+dx,wz=cz+dz,h=a+Math.toRadians(i<2?22.5*steer:0);
            double u=Math.cos(h),v=Math.sin(h);
            java.util.List<AxisAlignedBB> floor=r.world.getCollisionBoxes(null,
                new AxisAlignedBB(wx-1,cy-.59,wz-1,wx+1,cy+.03,wz+1));
            glBegin(GL_QUADS);
            for(AxisAlignedBB box:floor){
                double gap=cy-box.maxY;
                if(gap<-.025||gap>.58)continue;
                double fade=MathHelper.clamp(1-gap/.58,0,1);
                double width=1.55+.5*gap,length=1.80+.6*gap;
                shade(box,wx,wz,x+dx,y-cy,z+dz,u,v,width,length,fade*fade*(1-r.pose(pt)/16));
            }
            glEnd();
        }
        glDepthMask(true);glDisable(GL_BLEND);glColor4f(1,1,1,1);
    }
    @Override public void doRender(Rover r,double x,double y,double z,float yaw,float pt) {
        if(failed)return;
        Minecraft mc=Minecraft.getMinecraft();
        boolean first=RideClient.inCab(r)&&mc.gameSettings.thirdPersonView==0;
        float tick=r.pose(pt),t=tick/Pivot.LAST;
        AbstractClientPlayer[] players=new AbstractClientPlayer[4];
        int[] skins=new int[4];
        for(Entity e:r.getPassengers()){
            int i=r.seat(e);
            if(i<0||!(e instanceof AbstractClientPlayer)||e.isInvisible())continue;
            players[i]=(AbstractClientPlayer)e;
            if(first&&e==mc.player)continue;
            ResourceLocation id=players[i].getLocationSkin();
            mc.getTextureManager().bindTexture(id);
            skins[i]=mc.getTextureManager().getTexture(id).getGlTextureId();
        }
        glPushMatrix();glPushAttrib(GL_ALL_ATTRIB_BITS);
        try {
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);glDisable(GL_TEXTURE_2D);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            glEnable(GL_TEXTURE_2D);glDisable(GL_LIGHTING);glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);
            glDisable(GL_BLEND);glDisable(GL_FOG);glEnable(GL_DEPTH_TEST);glDepthMask(true);
            glShadeModel(GL_SMOOTH);glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_MODULATE);
            if(mesh==null){mesh=new PivotMesh();gauges=new Instruments();}
            float angle=r.renderYaw(pt),steer=r.lastTurn+(r.turn-r.lastTurn)*pt;
            double dist=r.prevWheel+(r.odometer-r.prevWheel)*pt;
            if(!r.pictured)contactShadows(r,pt,angle,steer,x,y,z);
            if(tick==0&&!r.pictured)beams.draw(r,pt,angle,x,y,z);
            glTranslated(x,y,z);glRotatef(-angle,0,1,0);
            glTranslated(0,Atmosphere.AXIS,0);
            glRotatef(r.flight.pitch(pt),1,0,0);glRotatef(-r.flight.bank(pt),0,0,1);
            glTranslated(0,-Atmosphere.AXIS,0);
            landingGear(r.flight.gear(pt));
            glRotatef(-90,1,0,0);
            glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
            try{
                OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);glDisableClientState(GL_TEXTURE_COORD_ARRAY);
                OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
                mesh.bind(tick);mesh.draw(0,r);
                for(int i=0;i<4;i++){
                    glPushMatrix();
                    if(tick<5){
                        double a=side(i),b=axle(i)-2.04;
                        glTranslated(a,b,.8);
                        if(i<2)glRotatef(-22.5f*steer,0,0,1);
                        glRotatef((float)Math.IEEEremainder(Math.toDegrees(dist/.796),360)*(1-tick/5),1,0,0);
                        glTranslated(-a,-b,-.8);
                    }
                    mesh.draw(7+i,r);glPopMatrix();
                }
                glPushMatrix();seat(0,tick);
                glTranslated(.446,1.424,1.219);glRotatef(-18*steer,0,.88295f,.46947f);glTranslated(-.446,-1.424,-1.219);
                mesh.draw(2,r);
                if(players[0]!=null)mesh.draw(3,r);
                glPopMatrix();
                for(int i=0;i<4;i++){
                    Entity rider=r.occupant(i);
                    if(players[i]==null)continue;
                    glPushMatrix();seat(i,tick);
                    if(i==0){
                        if(!first||players[0]!=mc.player)mesh.draw(11,r);
                        mesh.draw(4,r);
                    }else{
                        glTranslated(.826,0,0);
                        if(!first||rider!=mc.player)mesh.draw(5,r);
                    }
                    glPopMatrix();
                }
                glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
                mesh.draw(1,r);glDepthMask(true);glDisable(GL_BLEND);
            }finally{glPopClientAttrib();}
            for(int i=0;i<4;i++)if(skins[i]!=0){
                AbstractClientPlayer p=players[i];
                float look=p.prevRotationYawHead+MathHelper.wrapDegrees(p.rotationYawHead-p.prevRotationYawHead)*pt;
                glPushMatrix();seat(i,tick);
                head(p,skins[i],p==mc.player?steer*10:MathHelper.wrapDegrees(look-angle),p==mc.player?0:p.rotationPitch);
                glPopMatrix();
            }
            glColor4f(1,1,1,1);
            if(!r.pictured){glPushMatrix();seat(0,tick);gauges.draw(r,pt);glPopMatrix();}
        } catch(Throwable ex) {
            if(!failed)ex.printStackTrace();failed=true;
        } finally {
            glPopAttrib();glPopMatrix();
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        }
    }
}
