#version 120
varying vec2 coord;
uniform sampler2D cloud;
uniform vec4 view;
uniform float texel;
float hash(vec2 p) {
    vec3 t=fract(p.xyx*vec3(.1031,.1030,.0973));
    t+=dot(t,t.yzx+33.33);
    return fract((t.x+t.y)*t.z);
}
float noise(vec2 p){
    vec2 i=floor(p), f=fract(p);
    f=f*f*(3.-2.*f);
    return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y);
}
vec3 stars(vec2 p,float scale,vec3 c) {
    p*=scale;
    vec2 cell=floor(p);
    float id=hash(cell);
    vec2 offset=vec2(hash(cell+2.),hash(cell-1.2));
    float d=length(fract(p)-.15-.7*offset);
    float w=max(.053,scale*texel*2.);
    return c*step(.82,id)*(1.-smoothstep(.0,w,d))*min(1.,.052/w);
}
vec4 samplesAt(float r) {
    vec2 dx=vec2(r*texel,0.);
    vec2 dy=dx.yx;
    vec2 ne=(dx+dy)*.7071, nw=(dy-dx)*.7071;
    return (texture2D(cloud,coord+dx)+texture2D(cloud,coord-dx)+texture2D(cloud,coord+dy)+texture2D(cloud,coord-dy)+texture2D(cloud,coord+ne)+texture2D(cloud,coord-ne)+texture2D(cloud,coord+nw)+texture2D(cloud,coord-nw))*.125;
}
void main() {
    vec2 p=2.*(coord-.5);
    float r=length(p);
    vec4 src=texture2D(cloud,coord);
    vec4 halo=samplesAt(1.65)+samplesAt(3.65)*.43;
    vec2 shift=vec2(view.w,view.y-.276);
    float t=view.x*6.2831853;
    vec2 b=p+shift*.09+.01*vec2(sin(t),cos(t));
    float n=.56*noise(b*7.1)+.28*noise(b*18.0)+.16*noise(b*47.0);
    float pocket=1.-smoothstep(.04,.40,r+.147*(n-.5));
    vec3 nebula=vec3(.075,.021,.29)*pow(max(0.,n-.32),2.)
               +vec3(.008,.14,.19)*pow(max(0.,.49-n),2.);
    nebula+=stars(b,25.,vec3(.23,.51,.53))+stars(p-shift*.055,43.,vec3(.18,.32,.58))+
        stars(p+shift*.158,13.,vec3(.68,.55,.78));
    vec3 rad=src.rgb+.102*halo.rgb+nebula*pocket*smoothstep(.015,.115,r);
    float l=max(rad.r,max(rad.g,rad.b));
    // Preserve the five hues even at large particle density.
    vec3 colour=pow(max(vec3(0.),rad/(rad+.509)),vec3(.53));
    colour=mix(colour,vec3(1.),.54*smoothstep(.65,3.,l));
    float local=src.a+.52*halo.a;
    float cover=1.-exp(-5.6*local-10.*l);
    float dark=1.-smoothstep(.135,.695,r+(n-.5)*.27);
    float opacity=1.-(1.-cover)*(1.-dark);
    opacity*=1.-smoothstep(.91,1.,r);
    gl_FragColor=vec4(clamp(colour*1.44+.008,0.,1.),opacity);
}
