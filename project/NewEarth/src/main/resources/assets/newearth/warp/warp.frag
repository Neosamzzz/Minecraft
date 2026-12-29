#version 120
// The heading is -Z. Every effect is a function of the view ray, so side and
// rear windows see the same passage as the bridge.
varying vec3 ray;
uniform vec4 motion; // distance travelled, streak length, brightness, seconds
uniform vec4 field;  // plasma sheath, gravity well, flash, opacity
uniform vec3 cool;
uniform vec3 warm;
const float TAU=6.2831853;

float hash(vec2 p){
    vec3 t=fract(p.xyx*vec3(.1031,.1030,.0973));
    t+=dot(t,t.yzx+33.33);
    return fract((t.x+t.y)*t.z);
}
float hash3(vec3 p){
    p=fract(p*.1031);
    p+=dot(p,p.zyx+31.32);
    return fract((p.x+p.y)*p.z);
}
float noise(vec3 p){
    vec3 i=floor(p), f=fract(p);
    f=f*f*(3.-2.*f);
    vec2 e=vec2(0.,1.);
    return mix(mix(mix(hash3(i),hash3(i+e.yxx),f.x),mix(hash3(i+e.xyx),hash3(i+e.yyx),f.x),f.y),
               mix(mix(hash3(i+e.xxy),hash3(i+e.yxy),f.x),mix(hash3(i+e.xyy),hash3(i+e.yyy),f.x),f.y),f.z);
}

// Stars sit on cylinders around the flight path. A long exposure turns the same
// stars into lines that meet ahead of the ship and again behind it.
vec3 streaks(float turn,float slope,float across,float lanes,float spacing,float seed){
    float a=turn*lanes;
    float lane=floor(a);
    float r=.35+1.5*hash(vec2(lane,seed));
    float s=(r*slope+motion.x)/spacing+23.*hash(vec2(seed,lane));
    float cell=floor(s);
    vec2 id=vec2(lane+seed*17.,cell);
    float h=hash(id), k=hash(id+7.3);
    float side=abs(fract(a)-.5-.55*(k-.5))*TAU/lanes*across;
    float width=.0011+.0021*h*h;
    float dot_=width*r/(across*across*spacing);
    float reach=mix(min(dot_,.4),.46,motion.y);
    float along=(fract(s)-.5)/max(reach,.0001);
    float body=mix(exp(-2.2*along*along),smoothstep(-1.,.75,along)*smoothstep(1.,.82,along),motion.y);
    float line=exp(-side*side/(width*width));
    float lit=step(mix(.55,.18,motion.y),h)*(.35+.9*k);
    vec3 tint=mix(mix(vec3(1.),cool,.35+.65*motion.y),warm,step(.86,k)*.8);
    return tint*line*body*lit;
}

// Before the jump the sky is an even field of points.
vec3 points(vec3 d,float scale,float seed){
    vec3 a=abs(d);
    float m=max(a.x,max(a.y,a.z));
    vec2 uv=m==a.z?d.xy/d.z:(m==a.x?d.yz/d.x:d.zx/d.y);
    float face=m==a.z?sign(d.z):(m==a.x?2.+sign(d.x):5.+sign(d.y));
    vec2 p=uv*scale, id=floor(p)+face*61.+seed;
    float h=hash(id), k=hash(id+3.7);
    vec2 off=fract(p)-.5-.6*(vec2(hash(id+11.),hash(id+29.))-.5);
    float w=(.0010+.0021*h*h*h)*scale;
    return mix(mix(vec3(1.),cool,.4*k),warm,step(.85,k)*.6)*exp(-dot(off,off)/(w*w))*step(.62,h)*(.3+.9*k);
}

vec3 stars(float turn,float slope,float across){
    vec3 c=streaks(turn,slope,across,46.,1.7,1.)+streaks(turn,slope,across,83.,2.3,2.)
          +streaks(turn,slope,across,131.,2.9,3.);
    return c*smoothstep(.03,.24,across);
}

void main(){
    vec3 d=normalize(ray);
    float across=max(length(d.xy),.0005);
    float turn=atan(d.y,d.x)/TAU+.5;
    float ahead=-d.z;
    float angle=atan(across,ahead);
    float well=field.y, hole=0., ring=0., disc=0.;
    vec3 light=vec3(0.);
    if(well>.001){
        // Rays passing close to the well bend outwards. Beyond the shadow the
        // sky behind it is squeezed into arcs around the photon ring.
        float shadow=.115*well;
        float bent=angle-.030*well*well/max(angle,.02);
        float drag=.055*well*well/(angle+.10);
        hole=1.-smoothstep(shadow*.93,shadow*1.04,angle);
        ring=exp(-pow((angle-shadow*1.13)/(.012*well+.002),2.));
        float swirl=turn+drag-motion.w*.05;
        float t=(angle-shadow)/(.52*well+.001);
        vec3 q=vec3(cos(swirl*TAU)*2.6,sin(swirl*TAU)*2.6,log(angle+.02)*5.+motion.w*1.3);
        float gas=.62*noise(q*1.6)+.38*noise(q*4.1);
        disc=smoothstep(.0,.10,t)*exp(-3.2*max(t,0.))*pow(gas,1.8)*3.1*well;
        angle=abs(bent);
        turn=fract(turn+drag);
        across=max(sin(angle),.0005);
        ahead=cos(angle);
    }
    float slope=ahead/across;
    float drawn=smoothstep(.0,.22,motion.y);
    if(drawn<1.){
        vec3 q=vec3(cos((turn-.5)*TAU)*across,sin((turn-.5)*TAU)*across,-ahead);
        light+=(points(q,19.,0.)+points(q,37.,5.)*.7)*(1.-drawn)*(1.-hole);
    }
    if(drawn>0.) light+=stars(turn,slope,across)*motion.z*drawn*(1.-hole);
    float core=exp(-angle*angle*mix(60.,13.,motion.y));
    light+=mix(cool,vec3(1.),motion.y*(.2+.8*core))*core*motion.y*motion.y*motion.z*1.7*(1.-well);
    light+=cool*pow(across,3.)*motion.y*motion.z*.035;
    if(field.x>.001){
        // The sheath closes from the engines towards the bow.
        float front=mix(-1.25,1.2,field.x);
        float cover=1.-smoothstep(front-.55,front,ahead);
        float run=.42*slope+motion.x*.30;
        vec3 q=vec3(cos(turn*TAU)*1.9,sin(turn*TAU)*1.9,run);
        float bend=noise(q*1.3+3.);
        float veil=noise(vec3(q.xy*1.5+bend*1.8,run*.55));
        float fine=noise(vec3(q.xy*4.2+bend*3.,run*1.4+9.));
        float arc=pow(1.-abs(2.*noise(vec3(q.xy*2.1+bend*2.2,run*.8-motion.w*.7))-1.),16.);
        float hair=pow(1.-abs(2.*noise(vec3(q.xy*5.3-bend*2.,run*1.9+motion.w))-1.),22.);
        float depth=smoothstep(.02,.42,across);
        vec3 wall=cool*(.10+.62*pow(veil,2.2)+.26*fine*veil)+mix(cool,vec3(1.),.65)*(arc*1.05+hair*.5);
        light=light*(1.-.45*cover)+wall*cover*depth*motion.z;
        light+=mix(cool,vec3(1.),.12)*exp(-pow((ahead-front)/.16,2.))*(.35+.9*bend)*(1.-smoothstep(.7,1.,field.x))*.6*motion.z;
    }
    light+=mix(cool,mix(warm,vec3(1.),.25),smoothstep(.30,1.35,disc))*disc*motion.z;
    light+=mix(warm,vec3(1.),.6)*ring*1.5*well*(1.-hole);
    light*=1.-hole;
    light+=(cool*.16+mix(cool,vec3(1.),.7)*1.9*exp(-3.4*angle*angle))*field.z*(1.-hole);
    vec3 colour=vec3(.004,.007,.016)+light;
    colour=1.-exp(-1.35*colour);
    gl_FragColor=vec4(colour,field.w);
}
