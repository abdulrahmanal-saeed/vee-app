package app.vee

/*
 * One shader for every part of Vee. Lit parts get a light model close to the three.js page
 * (RoomEnvironment reflections, hemisphere + key light, clearcoat, ACES filmic, sRGB out);
 * unlit parts (screen, ring glow, comet, shadow) show their colours as they are.
 * Output is premultiplied alpha for the TextureView. Textures arrive premultiplied from Android bitmaps.
 */
internal const val VS="""
attribute vec3 aPos; attribute vec3 aNor; attribute vec2 aUv;
uniform mat4 uVP; uniform mat4 uModel; uniform mat3 uNormal;
varying vec3 vW; varying vec3 vN; varying vec2 vUv;
void main(){
  vec4 w=uModel*vec4(aPos,1.0);
  vW=w.xyz; vN=uNormal*aNor; vUv=aUv;
  gl_Position=uVP*w;
}
"""

internal const val FS="""
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec3 vW; varying vec3 vN; varying vec2 vUv;
uniform vec3 uCam; uniform vec4 uColor; uniform vec3 uPbr; uniform vec3 uFlags; uniform vec2 uUv;
uniform sampler2D uTex;
const vec3 KEY=vec3(-0.4924,0.7878,0.5909);

// A soft studio room: grey walls and floor, bright ceiling, four light panels (one front-left for the glossy spot).
vec3 room(vec3 d,float r){
  vec3 c=mix(vec3(0.24,0.23,0.28),vec3(0.9),smoothstep(-0.45,0.85,d.y));
  float s=mix(1200.0,5.0,r);
  float k=mix(1.0,0.10,sqrt(r));
  c+=vec3(5.0)*k*pow(max(dot(d,vec3(0.0,0.9701,0.2425)),0.0),s);
  c+=vec3(3.0)*k*pow(max(dot(d,vec3(-0.7643,0.4299,0.4777)),0.0),s*0.7);
  c+=vec3(1.8)*k*pow(max(dot(d,vec3(0.8504,0.2835,0.4428)),0.0),s*0.7);
  c+=vec3(4.0)*k*pow(max(dot(d,vec3(-0.4682,0.5722,0.6733)),0.0),s*1.5);
  return c;
}
vec3 aces(vec3 c){
  c*=1.05/0.6;
  mat3 i=mat3(0.59719,0.07600,0.02840, 0.35458,0.90834,0.13383, 0.04823,0.01566,0.83777);
  mat3 o=mat3(1.60475,-0.10208,-0.00327, -0.53108,1.10813,-0.07276, -0.07367,-0.00605,1.07602);
  c=i*c;
  vec3 a=c*(c+0.0245786)-0.000090537;
  vec3 b=c*(0.983729*c+0.4329510)+0.238081;
  return clamp(o*(a/b),0.0,1.0);
}
void main(){
  vec4 t=uFlags.y>0.5 ? texture2D(uTex,vUv*uUv) : vec4(1.0);
  if(t.a<uFlags.z) discard;
  if(uFlags.x>0.5){ // unlit: display colours, premultiplied
    vec4 o=vec4(uColor.rgb*t.rgb,t.a)*uColor.a;
    if(uPbr.z>0.0){ // glass on the screen: the light panels show as soft white spots
      vec3 N=normalize(vN); vec3 V=normalize(uCam-vW); vec3 R=reflect(-V,N);
      float g=0.85*pow(max(dot(R,vec3(-0.4682,0.5722,0.6733)),0.0),180.0)+0.35*pow(max(dot(R,vec3(0.0,0.9701,0.2425)),0.0),120.0);
      o.rgb+=vec3(g*uPbr.z)*o.a;
    }
    gl_FragColor=o;
    return;
  }
  vec3 albedo=uColor.rgb*pow(t.rgb/max(t.a,0.001),vec3(2.2));
  float metal=uPbr.x; float rough=clamp(uPbr.y,0.04,1.0); float coat=uPbr.z;
  vec3 N=normalize(vN); vec3 V=normalize(uCam-vW);
  if(dot(N,V)<0.0) N=-N;
  vec3 R=reflect(-V,N);
  float NV=max(dot(N,V),0.001); float NL=max(dot(N,KEY),0.0);
  vec3 H=normalize(KEY+V); float NH=max(dot(N,H),0.0);
  vec3 F0=mix(vec3(0.04),albedo,metal);
  vec3 Fr=F0+(max(vec3(1.0-rough),F0)-F0)*pow(1.0-NV,5.0);
  float a2=rough*rough*rough*rough;
  float dd=NH*NH*(a2-1.0)+1.0;
  float D=a2/(3.14159*dd*dd);
  float k=rough*rough*0.5;
  float vis=0.25/((NV*(1.0-k)+k)*(NL*(1.0-k)+k)+0.0001);
  vec3 hemi=mix(vec3(0.725,0.682,0.878),vec3(1.0),N.y*0.5+0.5)*0.6;
  vec3 irr=room(N,1.0)*0.32+hemi/3.14159;
  vec3 diffuse=albedo*(1.0-metal)*(irr+NL*1.6/3.14159);
  vec3 spec=Fr*room(R,rough)*(0.75-0.3*rough)+F0*D*vis*NL*1.6;
  vec3 c=diffuse*(1.0-Fr*(1.0-metal)*0.5)+spec;
  if(coat>0.0){
    float Fc=0.04+0.96*pow(1.0-NV,5.0);
    float ac=0.0016; float dc=NH*NH*(ac-1.0)+1.0;
    c=c*(1.0-coat*Fc)+coat*(0.8*Fc*room(R,0.04)+0.04*ac/(3.14159*dc*dc)*0.25*NL*1.6);
  }
  vec3 outc=pow(aces(c),vec3(1.0/2.2));
  float a=uColor.a;
  gl_FragColor=vec4(outc*a,a);
}
"""
