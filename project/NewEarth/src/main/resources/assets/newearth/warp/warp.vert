#version 120
varying vec3 ray;
void main(){
    ray=gl_Vertex.xyz;
    gl_Position=gl_ModelViewProjectionMatrix*gl_Vertex;
}
