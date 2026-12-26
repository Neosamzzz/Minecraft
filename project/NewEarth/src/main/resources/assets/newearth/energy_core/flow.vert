#version 120
attribute vec2 seed;
attribute vec4 shape;
attribute vec4 tint;
uniform vec4 view; // cycle, sin and cos of elevation, yaw
uniform vec2 density; // target resolution, sample weight
varying vec4 light;
float ease(float a, float b, float x) {
    float t=clamp((x-a)/(b-a),0.,1.);
    return t*t*t*(10.+t*(6.*t-15.));
}
void main(){
    float u=fract(seed.y+view.x*3.);
    float u2=u*u, u5=u2*u2*u;
    float r=1.24-.655*u-.485*u2-.10*u5;
    float theta=6.283185307*(seed.x+view.x)+.33*u2+.93*u5+.98*u5*u5*u5;
    float latitude=shape.x*.32-.16, edge=shape.z*.30-.06, sink=shape.w*.44+.14;
    float alpha=(1.-ease(.732,1.26,r+edge))*(1.-ease(1.114,1.233,r));
    alpha*=pow(clamp((r-.009)/(sink-.009),0.,1.),.73);
    float radius=.016*shape.y*alpha;
    float plane=r*sqrt(1.-latitude*latitude);
    vec2 xy=plane*vec2(cos(theta),sin(theta));
    vec3 p=vec3(xy.x, -view.z*xy.y+view.y*latitude*r, view.y*xy.y+view.z*latitude*r);
    p.xz=mat2(cos(view.w),sin(view.w),-sin(view.w),cos(view.w))*p.xz;
    float projection=6./(6.+p.z)/1.254;
    float d=radius*density.x*projection;
    float spark=smoothstep(.56,.93,max(tint.r,max(tint.g,tint.b)));
    float size=max(2.1,d*(1.+1.045*spark));
    float power=(d*d)/(size*size);
    vec3 energy=10.*pow(tint.rgb,vec3(2.5));
    energy=mix(energy,vec3(1.,.97,.95)*length(energy),.33*spark);
    energy*=mix(1.,2.42,spark);
    energy=mix(energy,vec3(.19,.12,.52)*length(energy),.936*(1.-ease(.026,.36,r)));
    light=vec4(energy, .035+.024*tint.w)*power*density.y;
    gl_Position=vec4(p.xy*projection,0.,1.);
    gl_PointSize=size;
}
