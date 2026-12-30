package newearth.scout;
import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import net.minecraft.util.math.*;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;
import static org.lwjgl.opengl.GL11.*;
public class Instruments {
    static final int C=0x8EEFFF,W=0xEAFBFF,A=0xFFAA43,T=0x8DF7C5,D=0x24465B,H=0x111E2B;
    static final int[][] font=new int[128][];
    static {
        font['0']=new int[]{14,17,19,21,25,17,14};
        font['1']=new int[]{4,12,4,4,4,4,14};
        font['2']=new int[]{30,1,1,14,16,16,31};
        font['3']=new int[]{30,1,1,14,1,1,30};
        font['4']=new int[]{17,17,17,31,1,1,1};
        font['5']=new int[]{31,16,16,30,1,1,30};
        font['6']=new int[]{14,16,16,30,17,17,14};
        font['7']=new int[]{31,1,2,4,8,8,8};
        font['8']=new int[]{14,17,17,14,17,17,14};
        font['9']=new int[]{14,17,17,15,1,1,14};
        font[' ']=new int[]{0,0,0,0,0,0,0};
        font['A']=new int[]{14,17,17,31,17,17,17};
        font['B']=new int[]{30,17,17,30,17,17,30};
        font['C']=new int[]{15,16,16,16,16,16,15};
        font['D']=new int[]{30,17,17,17,17,17,30};
        font['E']=new int[]{31,16,16,30,16,16,31};
        font['F']=new int[]{31,16,16,30,16,16,16};
        font['G']=new int[]{15,16,16,23,17,17,15};
        font['H']=new int[]{17,17,17,31,17,17,17};
        font['I']=new int[]{14,4,4,4,4,4,14};
        font['J']=new int[]{7,2,2,2,2,18,12};
        font['K']=new int[]{17,18,20,24,20,18,17};
        font['L']=new int[]{16,16,16,16,16,16,31};
        font['M']=new int[]{17,27,21,21,17,17,17};
        font['N']=new int[]{17,25,25,21,19,19,17};
        font['O']=new int[]{14,17,17,17,17,17,14};
        font['P']=new int[]{30,17,17,30,16,16,16};
        font['Q']=new int[]{14,17,17,17,21,18,13};
        font['R']=new int[]{30,17,17,30,20,18,17};
        font['S']=new int[]{15,16,16,14,1,1,30};
        font['T']=new int[]{31,4,4,4,4,4,4};
        font['U']=new int[]{17,17,17,17,17,17,14};
        font['V']=new int[]{17,17,17,17,17,10,4};
        font['W']=new int[]{17,17,17,21,21,21,10};
        font['X']=new int[]{17,17,10,4,10,17,17};
        font['Y']=new int[]{17,17,10,4,4,4,4};
        font['Z']=new int[]{31,1,2,4,8,16,31};
        font['/']=new int[]{1,1,2,4,8,16,16};
        font['.']=new int[]{0,0,0,0,0,6,6};
        font['-']=new int[]{0,0,0,31,0,0,0};
        font['+']=new int[]{0,4,4,31,4,4,0};
        font[':']=new int[]{0,4,4,0,4,4,0};
        font['%']=new int[]{17,1,2,4,8,16,17};
        font['>']=new int[]{0,16,8,4,8,16,0};
    }
    // A single texture atlas keeps the four physical glass surfaces in sync.
    final ByteBuffer data=BufferUtils.createByteBuffer(512*512*4).order(java.nio.ByteOrder.BIG_ENDIAN);
    private final int id;
    private int frame=-1,offX,offY,w,h;
    private Rover active;
    private static final int GRID=0x1C404B,MUTED=0x538595,SKY=0x64E3F5,SEA=0x1B626D,INK=0x08161F;
    private static final String[] CARDINAL={"N","NE","E","SE","S","SW","W","NW"};
    Instruments(){
        id=glGenTextures();glBindTexture(GL_TEXTURE_2D,id);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,512,512,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,0x812F);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,0x812F);
    }
    void surface(int x,int y,int width,int height){
        offX=x;offY=y;w=width;h=height;
        rect(0,0,w,h,INK);
    }
    void rect(int x,int y,int width,int height,int rgb){
        int val=(rgb<<8)|255;
        int start=Math.max(0,x),end=Math.min(w,x+width),bottom=Math.min(h,y+height);
        if(end<=start)return;
        for(int j=Math.max(0,y);j<bottom;j++){
            int row=512*(j+offY)+offX;
            for(int i=row+start;i<row+end;i++)data.putInt(4*i,val);
        }
    }
    void line(int ax,int ay,int bx,int by,int thickness,int color){
        int dx=Math.abs(bx-ax),dy=-Math.abs(by-ay),sx=ax<bx?1:-1,sy=ay<by?1:-1,err=dx+dy;
        for(;;){
            rect(ax-thickness/2,ay-thickness/2,thickness,thickness,color);
            if(ax==bx&&ay==by)break;
            int e=err*2;
            if(e>=dy){err+=dy;ax+=sx;}
            if(e<=dx){err+=dx;ay+=sy;}
        }
    }
    void txt(String str,int x,int y,int size,int color){
        for(int i=0;i<str.length();i++){
            int[] glyph=font[str.charAt(i)];if(glyph==null)continue;
            for(int j=0;j<7;j++)for(int k=0;k<5;k++)
                if((glyph[j]&(16>>k))!=0)rect(x+size*(i*6+k),y+j*size,size,size,color);
        }
    }
    void center(String str,int x,int y,int size,int color){
        txt(str,x-(6*str.length()-1)*size/2,y,size,color);
    }
    static String digits(int x){return x<10?"00"+x:x<100?"0"+x:String.valueOf(x);}
    static int floor(double v){return (int)Math.floor(v);}
    static int ground(World world,double x,double z){
        BlockPos p=new BlockPos(x,64,z);
        return world.isBlockLoaded(p)?world.getHeight(p).getY():-1;
    }
    private static final int CORAL=0xFF715B,FAINT=0x375866;
    private static final String[] CHANNELS={"BUS","DRV","AUX"};
    int batteryColor(int pct){return pct<=10?CORAL:pct<=25?A:T;}
    void primary(Rover r,int v,int heading,int alt){
        surface(0,0,500,164);
        boolean braking=(r.pedals()&16)!=0,empty=r.energy()==0;
        String gear=Rover.GEARS[r.gearSlot()];
        rect(124,6,2,152,GRID);rect(377,6,2,152,GRID);
        int pct=r.percent(),power=batteryColor(pct);
        // Always in the driver's direct line of sight, including when parked.
        center(empty?"EMPTY":"BAT",62,10,3,power);
        center(pct+"%",62,42,4,empty?CORAL:W);
        rect(12,85,96,30,power);rect(108,93,6,14,power);rect(15,88,90,24,INK);
        for(int j=0;j<10;j++)rect(17+j*9,90,6,20,j*10<pct?power:GRID);
        center(r.energy()+" FE",62,131,2,power);
        // Main readout and speed tape. Keep the largest type clear of the microdata.
        String state=empty?"F9 RESET":braking?"BRAKE":(r.pedals()&33)==33?"BOOST":"4WD  NAV";
        txt(state,141,7,2,empty?CORAL:braking?A:T);
        for(int i=0;i<15;i++)rect(249+i*8,8,5,10,(i<Math.abs(r.turn)*15)?A:i%3==0?MUTED:GRID);
        String value=v<10?"0"+v:String.valueOf(v);
        center(value,208,34,v<100?12:8,W);
        rect(295,32,60,52,braking?A:0x193D4B);
        center(gear,325,41,5,braking?INK:A);
        center("KM/H",325,97,3,SKY);
        for(int i=0;i<40;i++)rect(131+i*6,135,4,i%5==0?16:10,i<v?(i>=30?A:T):GRID);
        // Compass, altitude and side slip index.
        String facing=CARDINAL[((heading+22)/45)%8];
        txt("HDG",391,11,2,MUTED);txt(facing,451,9,3,SKY);
        center(digits(heading),438,43,5,W);
        for(int j=-6;j<=6;j++){
            int x=439+j*10-heading%10;
            if(x>388&&x<490)rect(x,100,2,j%3==0?15:7,MUTED);
        }
        line(432,88,438,95,3,A);line(438,95,444,88,3,A);
        center("ALT "+alt,438,131,2,C);
    }
    // Orthographic local navigation with contour returns rather than a sweeping raster.
    final int[] row=new int[35];
    private static final int[] LAND={0x0C2330,0x102E38,0x123C46,0x174651,0x1B5055,0x255B5E,0x316B69};
    void route(Rover r,double sin,double cos,int alt,int dir){
        surface(0,170,274,236);
        int cx=137,cy=190;
        for(int j=0;j<24;j++){
            int prev=0;
            for(int i=0;i<35;i++){
                double lateral=(i-17)*.9,forward=(j+.4)*dir;
                double x=r.posX-cos*lateral-sin*forward,z=r.posZ-sin*lateral+cos*forward;
                int top=ground(r.world,x,z),delta=top-alt;
                int level=MathHelper.clamp(delta,0,6),a=i*8-3,b=cy-7*j;
                int col=top<0?INK:delta<0?0x131D34:LAND[level];
                if(top>=0&&delta==0&&r.world.getBlockState(new BlockPos(x,top-1,z)).getBlock()==Blocks.CONCRETE)
                    col=0x173743;
                rect(a,b,8,7,col);
                if(j>0&&level/2!=row[i]/2)rect(a,b+6,8,1,SEA);
                if(i>0&&level/2!=prev/2)rect(a,b,1,7,SEA);
                prev=row[i]=level;
            }
        }
        // Range arcs, edge tick marks and fixed forward reference.
        for(int ring=8;ring<=24;ring+=8){
            double rad=ring*7;
            for(int d=-86;d<=86;d+=2){
                double a=Math.toRadians(d);
                rect(cx+(int)(rad*Math.sin(a)),cy-(int)(rad*Math.cos(a)),3,2,MUTED);
            }
            txt(""+ring,cx+10,cy-(int)rad+3,1,C);
        }
        for(int i=0;i<24;i++){
            int width=i%4==0?12:5,y=cy-7*i;
            rect(1,y,width,2,MUTED);rect(273-width,y,width,2,MUTED);
        }
        for(int d=0;d<180;d+=9)rect(cx,cy-d,2,4,SEA);
        for(int i=1;i<=17;i++){
            int x=cx+(int)(r.turn*i*i*.26*dir);
            rect(x-17,cy-9*i,3,5,C);rect(x+14,cy-9*i,3,5,C);
        }
        for(int i=0;i<11;i++)rect(cx-i,cy-17+2*i,i*2+1,2,i<8?W:A);
        rect(cx-2,cy-4,5,12,W);
        rect(0,0,w,27,INK);rect(0,27,w,2,SEA);
        txt(dir>0?"NAV":"REV",7,4,3,C);txt("TRK",82,7,2,T);
        for(int j=0;j<7;j++)rect(129+j*6,8,4,12,(r.ticksExisted/5+j)%7==0?W:SEA);
        txt("24 M",194,4,3,W);
        rect(0,199,w,37,INK);rect(0,199,w,2,SEA);
        txt("X "+floor(r.posX),8,207,2,C);txt("Y "+alt,104,207,2,T);txt("Z "+floor(r.posZ),192,207,2,C);
        for(int j=0;j<42;j++)rect(11+j*6,228,4,3,j%11==0?A:GRID);
        // Navigation bugs and two compact attitude ladders.
        for(int d=-1;d<=1;d+=2){
            int x=cx+d*91;
            for(int k=0;k<8;k++)rect(x-8,61+k*9,k%3==0?16:8,2,MUTED);
            int mark=d==1?(int)(r.turn*27):(int)(r.speed*55);
            rect(x-10,95-mark,20,3,d==1?A:T);
        }
    }
    void flight(Rover r,int heading,int alt){
        surface(0,0,500,164);
        double tilt=Math.tan(Math.toRadians(r.flight.bank));
        int level=81-Math.round(r.flight.pitch*1.25f);
        for(int dx=-70;dx<=70;dx++){
            int dy=(int)Math.sqrt(4900-dx*dx),y=level+(int)Math.round(dx*tilt);
            int horizon=MathHelper.clamp(y,81-dy,81+dy);
            rect(244+dx,81-dy,1,horizon-81+dy,0x1A5675);
            rect(244+dx,horizon,1,81+dy-horizon,0x663C28);
            for(int j=-5;j<=5;j++){
                int py=y+14*j;
                if(Math.abs(py-81)<dy&&Math.abs(dx)<(j==0?70:j%2==0?29:13))
                    rect(244+dx,py,1,j==0?3:2,W);
            }
        }
        line(180,81,222,81,5,A);line(222,81,239,95,5,A);
        line(309,81,267,81,5,A);line(267,81,250,95,5,A);
        rect(241,78,6,6,A);
        for(int i=0;i<17;i++){
            int width=i%4==0?21:9;
            rect(143-width,10+i*9,width,2,SKY);rect(348,10+i*9,width,2,SKY);
        }
        txt("AIR",12,10,3,A);txt("ALT",392,10,3,T);
        center(digits((int)Math.round(Math.abs(r.speed)*72)),59,52,6,W);
        center(""+alt,427,52,6,W);
        txt("KM/H",14,106,2,C);txt("HDG "+digits(heading),379,108,2,SKY);
        txt("BAT "+r.percent()+"%",12,137,2,batteryColor(r.percent()));
        String status=!r.expanded()?"PIVOT":r.flight.grounded?"LANDED":r.energy()==0?"NO POWER":
            (r.pedals()&64)!=0?"DESCENT":(r.pedals()&16)!=0?"CLIMB":(r.pedals()&33)==33?"BOOST":
            (r.pedals()&2)!=0?"REVERSE":r.speed<.01?"HOVER":"CRUISE";
        center(status,424,137,2,r.energy()==0?CORAL:A);
    }
    void power(Rover r){
        surface(280,170,228,140);
        int pct=r.percent(),tick=(int)r.pose(1);
        txt("BAT",8,8,2,C);txt(pct+"%",61,6,3,batteryColor(pct));
        txt(r.energy()+"FE",138,8,2,W);
        for(int j=0;j<25;j++)rect(8+8*j,37,6,13,4*j<pct?batteryColor(pct):GRID);
        if(r.expanded()){
            txt("AGL",8,62,2,C);
            int surface=ground(r.world,r.posX,r.posZ);
            txt(surface<0?"---":Math.max(0,(int)Math.round(r.posY-surface))+" M",63,62,2,W);
        }else{txt("RNG",8,62,2,C);txt((int)(r.energy()/Rover.COST_PER_BLOCK)+" M",63,62,2,W);}
        rect(8,87,210,2,GRID);
        txt(tick==0?"ROVER":tick==Pivot.LAST?"FLIGHT":"PIVOT",8,98,2,A);
        txt((tick*100/Pivot.LAST)+"%",154,98,2,W);
        rect(8,122,210,5,GRID);rect(8,122,210*tick/Pivot.LAST,5,A);
    }
    // A compact three-channel scope: the decorative signal traces and level
    // meters react to road speed, steering and braking, independently of charge.
    void telemetry(Rover r,int v){
        surface(0,412,336,100);
        int t=r.ticksExisted;
        for(int x=52;x<219;x+=12)rect(x,2,1,96,GRID);
        for(int i=0;i<3;i++){
            int cy=17+i*33,col=i==0?T:i==1?SKY:A;
            rect(0,cy+15,w,1,GRID);
            txt(CHANNELS[i],3,cy-7,2,col);
            rect(52,cy,166,1,FAINT);
            double load=i==0?r.percent()*.008:i==1?v/38.:Math.abs(r.turn);
            int prev=cy;
            for(int j=0;j<84;j++){
                double q=(j+t*1.5)*.21;
                double a=i==0?.65*Math.sin(q)+.35*Math.sin(3*q):
                        i==1?.60*Math.sin(q*2.3)+.35*Math.cos(1.9*q):
                        .6*Math.sin(q*.72)+.34*Math.sin(q*4.5);
                int val=cy-(int)((6+6*load)*a);
                if(j>0)line(50+2*j,prev,52+2*j,val,2,col);
                prev=val;
            }
            int num=(int)(10*(i==0?321+load*65:i==1?18+load*75:31+load*14)+6*Math.sin(t*.27+i));
            txt((num/10)+"."+(num%10),226,cy-7,2,W);
            int n=MathHelper.clamp((int)(4+load*5+Math.sin(t*.28+i)*2),1,10);
            for(int k=0;k<10;k++)rect(293+4*k,cy-8,3,16,k>=n?GRID:k>=8?A:col);
        }
        int cursor=52+(t*3)%163;rect(cursor,2,2,96,FAINT);rect(cursor-2,2,6,4,W);
    }
    void refresh(Rover car){
        int v=(int)Math.round(Math.abs(car.speed)*72);
        int heading=Math.floorMod(Math.round(car.rotationYaw)+180,360);
        int alt=floor(car.posY+.01),dir=car.speed<-.001?-1:1;
        double a=Math.toRadians(car.rotationYaw);
        if(car.pose(1)>Pivot.LAST*.48f)flight(car,heading,floor(car.posY+Pivot.sample(Pivot.lift,car.pose(1))));
        else primary(car,v,heading,alt);
        route(car,Math.sin(a),Math.cos(a),alt,dir);
        power(car);
        telemetry(car,v);
        data.rewind();
        glTexSubImage2D(GL_TEXTURE_2D,0,0,0,512,512,GL_RGBA,GL_UNSIGNED_BYTE,data);
    }
    void draw(Rover r,float pt){
        glBindTexture(GL_TEXTURE_2D,id);
        if(active!=r||frame!=r.ticksExisted){active=r;frame=r.ticksExisted;refresh(r);}
        panel(.400,1.151,1.346,23,0,0,.029,.405,.153,0,0,500,164);
        panel(-.002,1.112,1.369,35,-5,0,.038,.261,.230,0,170,274,236);
        panel(0,1.392,1.175,63,0,-.056,.035,.226,.139,280,170,228,140);
        panel(-.3955,1.131,1.303,20,0,-.005,.043,.346,.121,0,412,336,100);
    }
    static void panel(double cx,double cy,double cz,double tilt,double yaw,double y0,double depth,double w,double h,int u,int v,int width,int height) {
        double t=Math.toRadians(tilt),r=Math.toRadians(yaw);
        glBegin(GL_QUADS);
        for(int k=0;k<4;k++){
            int i=k==1||k==2?1:0,j=k>=2?1:0;
            double x=(.5-i)*w,y=(.5-j)*h+y0,dy=depth*Math.cos(t)-Math.sin(t)*y;
            glTexCoord2d((u+i*width)/512.,(v+j*height)/512.);
            glVertex3d(cx+x*Math.cos(r)-dy*Math.sin(r),cy+x*Math.sin(r)+dy*Math.cos(r),cz+y*Math.cos(t)+depth*Math.sin(t));
        }
        glEnd();
    }
}
