package app.vee

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal reader for Vee's glTF 2.0 binary (assets/vee.glb, made in the vee-character repo, "Claude Duet/3d").
 * It reads only what that file uses: nodes with TRS, indexed triangle meshes (POSITION, NORMAL, TEXCOORD_0),
 * metallic-roughness materials (+ unlit, clearcoat, transmission, alpha modes), PNG images and the ear colour variants.
 */
class GlbMesh(val positions:FloatArray,val normals:FloatArray,val uvs:FloatArray,val indices:ShortArray,
              val material:Int,val variants:Map<Int,Int>)

class GlbMaterial(val name:String,val base:FloatArray,val metallic:Float,val roughness:Float,val texture:Int?,
                  val unlit:Boolean,val blend:Boolean,val alphaCutoff:Float,val clearcoat:Float,val transmission:Float)

class GlbNode(val name:String,val mesh:Int?,val translation:FloatArray,val rotation:FloatArray,val scale:FloatArray,val children:IntArray)

class Glb(val nodes:List<GlbNode>,val meshes:List<List<GlbMesh>>,val materials:List<GlbMaterial>,
          val images:List<ByteArray>,val textureImage:List<Int>,val variants:List<String>,val roots:IntArray){
    fun node(name:String)=nodes.indexOfFirst { it.name==name }
    fun variant(name:String)=variants.indexOf(name)

    companion object {
        fun parse(bytes:ByteArray):Glb {
            val buf=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(buf.getInt(0)==0x46546C67) { "not a glb file" }
            require(buf.getInt(4)==2) { "glTF version must be 2" }
            var off=12
            var json:JSONObject?=null
            var bin:ByteBuffer?=null
            while(off+8<=bytes.size){
                val len=buf.getInt(off); val type=buf.getInt(off+4)
                if(type==0x4E4F534A) json=JSONObject(String(bytes,off+8,len,Charsets.UTF_8))
                else if(type==0x004E4942) bin=ByteBuffer.wrap(bytes,off+8,len).slice().order(ByteOrder.LITTLE_ENDIAN)
                off+=8+len
            }
            val j=json ?: error("glb has no JSON chunk")
            val data=bin ?: error("glb has no binary chunk")
            val views=j.optJSONArray("bufferViews") ?: JSONArray()
            val accessors=j.optJSONArray("accessors") ?: JSONArray()

            fun view(i:Int):Triple<Int,Int,Int> {
                val v=views.getJSONObject(i)
                return Triple(v.optInt("byteOffset",0),v.getInt("byteLength"),v.optInt("byteStride",0))
            }
            fun floats(index:Int,size:Int):FloatArray {
                val a=accessors.getJSONObject(index)
                require(a.getInt("componentType")==5126) { "accessor $index is not float" }
                val count=a.getInt("count")
                val (vo,_,stride)=view(a.getInt("bufferView"))
                val step=if(stride>0) stride else size*4
                val start=vo+a.optInt("byteOffset",0)
                return FloatArray(count*size){ val e=it/size; val c=it%size; data.getFloat(start+e*step+c*4) }
            }
            fun indices(index:Int):ShortArray {
                val a=accessors.getJSONObject(index)
                val count=a.getInt("count")
                val (vo,_,_)=view(a.getInt("bufferView"))
                val start=vo+a.optInt("byteOffset",0)
                return when(a.getInt("componentType")){
                    5121 -> ShortArray(count){ (data.get(start+it).toInt() and 0xff).toShort() }
                    5123 -> ShortArray(count){ data.getShort(start+it*2) }
                    5125 -> ShortArray(count){ val v=data.getInt(start+it*4); require(v in 0..65535) { "index too large" }; v.toShort() }
                    else -> error("bad index type")
                }
            }
            fun JSONArray?.floats(default:FloatArray)=if(this==null) default else FloatArray(length()){ getDouble(it).toFloat() }

            val meshes=(j.optJSONArray("meshes") ?: JSONArray()).let { arr ->
                List(arr.length()){ m ->
                    val prims=arr.getJSONObject(m).getJSONArray("primitives")
                    List(prims.length()){ p ->
                        val prim=prims.getJSONObject(p)
                        require(prim.optInt("mode",4)==4) { "only triangle meshes are supported" }
                        val at=prim.getJSONObject("attributes")
                        val pos=floats(at.getInt("POSITION"),3)
                        val nor=if(at.has("NORMAL")) floats(at.getInt("NORMAL"),3) else FloatArray(pos.size)
                        val uv=if(at.has("TEXCOORD_0")) floats(at.getInt("TEXCOORD_0"),2) else FloatArray(pos.size/3*2)
                        val idx=if(prim.has("indices")) indices(prim.getInt("indices")) else ShortArray(pos.size/3){ it.toShort() }
                        val variants=HashMap<Int,Int>()
                        prim.optJSONObject("extensions")?.optJSONObject("KHR_materials_variants")?.optJSONArray("mappings")?.let { maps ->
                            for(k in 0 until maps.length()){
                                val mp=maps.getJSONObject(k)
                                val vs=mp.getJSONArray("variants")
                                for(v in 0 until vs.length()) variants[vs.getInt(v)]=mp.getInt("material")
                            }
                        }
                        GlbMesh(pos,nor,uv,idx,prim.optInt("material",-1),variants)
                    }
                }
            }
            val materials=(j.optJSONArray("materials") ?: JSONArray()).let { arr ->
                List(arr.length()){ i ->
                    val m=arr.getJSONObject(i)
                    val pbr=m.optJSONObject("pbrMetallicRoughness") ?: JSONObject()
                    val ext=m.optJSONObject("extensions") ?: JSONObject()
                    GlbMaterial(m.optString("name"),pbr.optJSONArray("baseColorFactor").floats(floatArrayOf(1f,1f,1f,1f)),
                        pbr.optDouble("metallicFactor",1.0).toFloat(),pbr.optDouble("roughnessFactor",1.0).toFloat(),
                        pbr.optJSONObject("baseColorTexture")?.getInt("index"),ext.has("KHR_materials_unlit"),
                        m.optString("alphaMode")=="BLEND",
                        if(m.optString("alphaMode")=="MASK") m.optDouble("alphaCutoff",.5).toFloat() else 0f,
                        ext.optJSONObject("KHR_materials_clearcoat")?.optDouble("clearcoatFactor",0.0)?.toFloat() ?: 0f,
                        ext.optJSONObject("KHR_materials_transmission")?.optDouble("transmissionFactor",0.0)?.toFloat() ?: 0f)
                }
            }
            val images=(j.optJSONArray("images") ?: JSONArray()).let { arr ->
                List(arr.length()){ i ->
                    val (vo,len,_)=view(arr.getJSONObject(i).getInt("bufferView"))
                    ByteArray(len).also { out -> for(k in 0 until len) out[k]=data.get(vo+k) }
                }
            }
            val textures=(j.optJSONArray("textures") ?: JSONArray()).let { arr -> List(arr.length()){ arr.getJSONObject(it).getInt("source") } }
            val nodes=(j.optJSONArray("nodes") ?: JSONArray()).let { arr ->
                List(arr.length()){ i ->
                    val n=arr.getJSONObject(i)
                    require(!n.has("matrix")) { "node matrices are not supported" }
                    val kids=n.optJSONArray("children")
                    GlbNode(n.optString("name","node$i"),if(n.has("mesh")) n.getInt("mesh") else null,
                        n.optJSONArray("translation").floats(floatArrayOf(0f,0f,0f)),
                        n.optJSONArray("rotation").floats(floatArrayOf(0f,0f,0f,1f)),
                        n.optJSONArray("scale").floats(floatArrayOf(1f,1f,1f)),
                        if(kids==null) IntArray(0) else IntArray(kids.length()){ kids.getInt(it) })
                }
            }
            val variants=j.optJSONObject("extensions")?.optJSONObject("KHR_materials_variants")?.optJSONArray("variants")?.let { arr ->
                List(arr.length()){ arr.getJSONObject(it).getString("name") } } ?: emptyList()
            val scenes=j.optJSONArray("scenes")
            val roots=scenes?.getJSONObject(j.optInt("scene",0))?.optJSONArray("nodes")?.let { r -> IntArray(r.length()){ r.getInt(it) } } ?: IntArray(0)
            return Glb(nodes,meshes,materials,images,textures,variants,roots)
        }
    }
}
