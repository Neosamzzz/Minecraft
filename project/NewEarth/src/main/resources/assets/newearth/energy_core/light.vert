#version 120
varying vec2 coord;
void main(){
    coord=gl_Vertex.xy*.5+.5;
    gl_Position=vec4(gl_Vertex.xy,0.,1.);
}
