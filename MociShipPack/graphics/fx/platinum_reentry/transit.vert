#version 120
varying vec2 local,plate;
varying float border;
void main(){
    local=gl_MultiTexCoord0.xy;
    border=gl_MultiTexCoord1.x;
    plate=gl_MultiTexCoord2.xy;
    gl_Position=gl_ModelViewProjectionMatrix*gl_Vertex;
}
