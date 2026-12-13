package com.example.rubblelab

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Small GLB 2.0 loader for static triangle meshes.
 * Supports embedded binary data, float POSITION attributes, and unsigned indices.
 * It intentionally ignores animation, skins, and node transforms.
 */
data class GlbPart(val name: String, val vertices: FloatArray)

object GlbLoader {
    fun load(bytes: ByteArray): List<GlbPart> {
        require(bytes.size >= 20) { "File is too small to be a GLB model." }
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(data.int == 0x46546C67) { "Not a GLB file." }
        val version = data.int
        require(version == 2) { "Only GLB 2.0 files are supported." }
        val totalLength = data.int
        require(totalLength <= bytes.size && totalLength >= 20) { "Invalid GLB length." }

        val jsonLength = data.int
        val jsonType = data.int
        require(jsonType == 0x4E4F534A && jsonLength > 0 && 20L + jsonLength <= totalLength) {
            "GLB JSON section is missing."
        }
        val jsonBytes = ByteArray(jsonLength)
        data.get(jsonBytes)
        val json = JSONObject(String(jsonBytes, Charsets.UTF_8).trimEnd('\u0000', ' ', '\n', '\r', '\t'))

        var binary: ByteArray? = null
        while (data.position() + 8 <= totalLength) {
            val length = data.int
            val type = data.int
            if (length < 0 || data.position().toLong() + length > totalLength) break
            if (type == 0x004E4942) {
                binary = ByteArray(length)
                data.get(binary)
                break
            } else {
                data.position(data.position() + length)
            }
        }
        val bin = binary ?: throw IllegalArgumentException("This GLB has no embedded model data.")
        val views = json.optJSONArray("bufferViews") ?: throw IllegalArgumentException("No model buffer views found.")
        val accessors = json.optJSONArray("accessors") ?: throw IllegalArgumentException("No model accessors found.")
        val meshes = json.optJSONArray("meshes") ?: throw IllegalArgumentException("No meshes found.")
        val result = mutableListOf<GlbPart>()

        fun accessorBytes(accessorIndex: Int): Pair<JSONObject, Int> {
            val accessor = accessors.getJSONObject(accessorIndex)
            val view = views.getJSONObject(accessor.getInt("bufferView"))
            val offset = view.optInt("byteOffset", 0) + accessor.optInt("byteOffset", 0)
            return Pair(accessor, offset)
        }

        for (mi in 0 until meshes.length()) {
            val meshName = meshes.getJSONObject(mi).optString("name", "Building part ${mi + 1}")
            val primitives = meshes.getJSONObject(mi).optJSONArray("primitives") ?: continue
            for (pi in 0 until primitives.length()) {
                val primitive = primitives.getJSONObject(pi)
                if (primitive.optInt("mode", 4) != 4) continue
                val attributes = primitive.optJSONObject("attributes") ?: continue
                if (!attributes.has("POSITION")) continue
                val positionIndex = attributes.getInt("POSITION")
                val (positionAccessor, positionOffset) = accessorBytes(positionIndex)
                if (positionAccessor.optInt("componentType") != 5126) continue
                val count = positionAccessor.getInt("count")
                val view = views.getJSONObject(positionAccessor.getInt("bufferView"))
                val stride = view.optInt("byteStride", 12)
                val positions = ArrayList<Float>(count * 3)
                for (i in 0 until count) {
                    val base = positionOffset + i * stride
                    require(base >= 0 && base + 12 <= bin.size) { "Model vertex data is incomplete." }
                    positions.add(binFloat(bin, base))
                    positions.add(binFloat(bin, base + 4))
                    positions.add(binFloat(bin, base + 8))
                }

                val indices = mutableListOf<Int>()
                if (primitive.has("indices")) {
                    val (indexAccessor, indexOffset) = accessorBytes(primitive.getInt("indices"))
                    val indexView = views.getJSONObject(indexAccessor.getInt("bufferView"))
                    val component = indexAccessor.getInt("componentType")
                    val indexCount = indexAccessor.getInt("count")
                    val step = when (component) { 5121 -> 1; 5123 -> 2; 5125 -> 4; else -> 0 }
                    require(step != 0) { "Unsupported model index format." }
                    for (i in 0 until indexCount) {
                        val at = indexOffset + i * step
                        require(at >= 0 && at + step <= bin.size) { "Model index data is incomplete." }
                        val value = when (component) {
                            5121 -> bin[at].toInt() and 0xff
                            5123 -> ByteBuffer.wrap(bin, at, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff
                            else -> ByteBuffer.wrap(bin, at, 4).order(ByteOrder.LITTLE_ENDIAN).int
                        }
                        indices.add(value)
                    }
                } else {
                    for (i in 0 until count) indices.add(i)
                }
                val expanded = ArrayList<Float>()
                for (index in indices) {
                    if (index < 0 || index >= count) continue
                    expanded.add(positions[index * 3])
                    expanded.add(positions[index * 3 + 1])
                    expanded.add(positions[index * 3 + 2])
                }
                if (expanded.size >= 9) result.add(GlbPart("$meshName - section ${pi + 1}", expanded.toFloatArray()))
            }
        }
        require(result.isNotEmpty()) { "No supported triangle meshes were found in this GLB." }
        return result
    }

    private fun binFloat(bytes: ByteArray, offset: Int): Float =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).float
}
