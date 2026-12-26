#version 120
varying vec4 light;
void main() {
    vec2 d=gl_PointCoord*2.-1.;
    float f=max(0.,1.-dot(d,d));
    gl_FragColor=light*pow(f,1.6);
}
