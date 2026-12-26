package com.aurelith.kubecurios.visual.vfx;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Minimal pure-Java static glTF 2.0 binary (.glb) parser.
 * Placed in common package so automated server-side tests can validate parsing without client classes.
 */
public final class GlbParser {
    public static final int GLB_MAGIC = 0x46546C67;       // "glTF"
    public static final int CHUNK_JSON = 0x4E4F534A;      // "JSON"
    public static final int CHUNK_BIN = 0x004E4942;       // "BIN\0"
    public static final int MAX_TRIANGLES = 10_000;
    public static final int MAX_FILE_BYTES = 16 * 1024 * 1024;

    private static final int COMPONENT_UNSIGNED_BYTE = 5121;
    private static final int COMPONENT_UNSIGNED_SHORT = 5123;
    private static final int COMPONENT_UNSIGNED_INT = 5125;
    private static final int COMPONENT_FLOAT = 5126;
    private static final int MODE_TRIANGLES = 4;

    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private GlbParser() {}

    /** Flattened, world-baked triangle primitive. Each 3 consecutive vertices form one triangle. */
    public record Primitive(
            float[] positions,  // 3 floats per vertex
            float[] normals,    // 3 floats per vertex
            float[] uvs,        // 2 floats per vertex
            int[] indices,      // 3 indices per triangle
            int baseColorArgb,  // sRGB tint from baseColorFactor
            int textureIndex    // index into ParsedModel.embeddedPngs, or -1
    ) {
        public int triangleCount() {
            return indices.length / 3;
        }
    }

    public record ParsedModel(
            List<Primitive> primitives,
            List<byte[]> embeddedPngs,
            int triangleCount,
            List<String> warnings
    ) {}

    public static ParsedModel parse(byte[] data) {
        if (data == null || data.length < 12) {
            throw new IllegalArgumentException("Invalid GLB: file shorter than 12-byte header");
        }
        if (data.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("Invalid GLB: file exceeds max size " + MAX_FILE_BYTES + " bytes");
        }
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int magic = buf.getInt();
        int version = buf.getInt();
        int totalLength = buf.getInt();
        if (magic != GLB_MAGIC) {
            throw new IllegalArgumentException("Invalid GLB magic: 0x" + Integer.toHexString(magic));
        }
        if (version != 2) {
            throw new IllegalArgumentException("Unsupported glTF version: " + version + " (expected 2)");
        }
        if (totalLength < 12 || totalLength > data.length) {
            throw new IllegalArgumentException("Invalid GLB length: " + totalLength + " (buffer " + data.length + ")");
        }

        String jsonText = null;
        byte[] binChunk = new byte[0];
        while (buf.position() + 8 <= totalLength) {
            int chunkLength = buf.getInt();
            int chunkType = buf.getInt();
            if (chunkLength < 0 || buf.position() + chunkLength > totalLength) {
                throw new IllegalArgumentException("Corrupt GLB chunk length: " + chunkLength);
            }
            if (chunkType == CHUNK_JSON && jsonText == null) {
                jsonText = new String(data, buf.position(), chunkLength, StandardCharsets.UTF_8);
            } else if (chunkType == CHUNK_BIN && binChunk.length == 0) {
                binChunk = new byte[chunkLength];
                System.arraycopy(data, buf.position(), binChunk, 0, chunkLength);
            }
            buf.position(buf.position() + chunkLength);
        }
        if (jsonText == null) {
            throw new IllegalArgumentException("Invalid GLB: missing JSON chunk");
        }

        JsonObject root;
        try {
            root = JsonParser.parseString(jsonText).getAsJsonObject();
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Invalid GLB JSON chunk: " + ex.getMessage(), ex);
        }

        var warnings = new ArrayList<String>();
        if (root.has("skins")) {
            warnings.add("GLB contains skins (ignored; only static geometry is supported)");
        }
        if (root.has("animations")) {
            warnings.add("GLB contains animations (ignored; use VFX rotExpr/scaleExpr instead)");
        }

        JsonArray bufferViews = arrayOrNull(root, "bufferViews");
        JsonArray accessors = arrayOrNull(root, "accessors");
        JsonArray meshes = arrayOrNull(root, "meshes");
        JsonArray nodes = arrayOrNull(root, "nodes");
        JsonArray materials = arrayOrNull(root, "materials");
        JsonArray textures = arrayOrNull(root, "textures");
        JsonArray images = arrayOrNull(root, "images");
        ByteBuffer binBuf = ByteBuffer.wrap(binChunk).order(ByteOrder.LITTLE_ENDIAN);

        var embeddedPngs = new ArrayList<byte[]>();
        Map<Integer, Integer> imageToPngIdx = new HashMap<>();
        if (images != null) {
            for (int i = 0; i < images.size(); i++) {
                JsonObject img = images.get(i).getAsJsonObject();
                if (img.has("uri")) {
                    warnings.add("Image " + i + " uses external URI (unsupported; skipped)");
                    continue;
                }
                if (!img.has("bufferView") || bufferViews == null) {
                    continue;
                }
                String mime = img.has("mimeType") ? img.get("mimeType").getAsString() : "";
                if (!mime.isEmpty() && !"image/png".equals(mime)) {
                    warnings.add("Image " + i + " has unsupported mimeType '" + mime + "' (only image/png supported)");
                    continue;
                }
                int bvIdx = img.get("bufferView").getAsInt();
                if (bvIdx < 0 || bvIdx >= bufferViews.size()) {
                    continue;
                }
                JsonObject bv = bufferViews.get(bvIdx).getAsJsonObject();
                int offset = intOr(bv, "byteOffset", 0);
                int len = intOr(bv, "byteLength", 0);
                if (offset < 0 || len < PNG_MAGIC.length || offset + len > binChunk.length) {
                    warnings.add("Image " + i + " bufferView out of bounds");
                    continue;
                }
                if (!startsWith(binChunk, offset, PNG_MAGIC)) {
                    warnings.add("Image " + i + " is not a valid PNG payload");
                    continue;
                }
                byte[] png = new byte[len];
                System.arraycopy(binChunk, offset, png, 0, len);
                imageToPngIdx.put(i, embeddedPngs.size());
                embeddedPngs.add(png);
            }
        }

        var primitives = new ArrayList<Primitive>();
        int[] triCounter = {0};

        if (meshes != null && nodes != null) {
            JsonArray scenes = arrayOrNull(root, "scenes");
            if (scenes != null && !scenes.isEmpty()) {
                int defaultScene = Math.clamp(intOr(root, "scene", 0), 0, scenes.size() - 1);
                JsonArray sceneNodes = arrayOrNull(scenes.get(defaultScene).getAsJsonObject(), "nodes");
                if (sceneNodes != null) {
                    for (JsonElement el : sceneNodes) {
                        walkNode(el.getAsInt(), new Matrix4f(), nodes, meshes, accessors, bufferViews, binBuf,
                                materials, textures, imageToPngIdx, primitives, triCounter, warnings, 0);
                    }
                }
            } else {
                boolean[] isChild = new boolean[nodes.size()];
                for (int i = 0; i < nodes.size(); i++) {
                    JsonArray children = arrayOrNull(nodes.get(i).getAsJsonObject(), "children");
                    if (children != null) {
                        for (JsonElement child : children) {
                            int childIdx = child.getAsInt();
                            if (childIdx >= 0 && childIdx < isChild.length) {
                                isChild[childIdx] = true;
                            }
                        }
                    }
                }
                for (int i = 0; i < nodes.size(); i++) {
                    if (!isChild[i]) {
                        walkNode(i, new Matrix4f(), nodes, meshes, accessors, bufferViews, binBuf,
                                materials, textures, imageToPngIdx, primitives, triCounter, warnings, 0);
                    }
                }
            }
        } else if (meshes != null) {
            Matrix4f identity = new Matrix4f();
            for (int i = 0; i < meshes.size(); i++) {
                extractMesh(meshes.get(i).getAsJsonObject(), identity, accessors, bufferViews, binBuf,
                        materials, textures, imageToPngIdx, primitives, triCounter, warnings);
            }
        }

        return new ParsedModel(List.copyOf(primitives), List.copyOf(embeddedPngs), triCounter[0], List.copyOf(warnings));
    }

    private static void walkNode(int nodeIdx, Matrix4f parent, JsonArray nodes, JsonArray meshes,
                                 JsonArray accessors, JsonArray bufferViews, ByteBuffer binBuf,
                                 JsonArray materials, JsonArray textures, Map<Integer, Integer> imageToPngIdx,
                                 List<Primitive> out, int[] triCounter, List<String> warnings, int depth) {
        if (depth > 32 || nodeIdx < 0 || nodeIdx >= nodes.size()) {
            return;
        }
        JsonObject node = nodes.get(nodeIdx).getAsJsonObject();
        Matrix4f local = nodeMatrix(node);
        Matrix4f world = new Matrix4f(parent).mul(local);
        if (node.has("mesh") && meshes != null) {
            int meshIdx = node.get("mesh").getAsInt();
            if (meshIdx >= 0 && meshIdx < meshes.size()) {
                extractMesh(meshes.get(meshIdx).getAsJsonObject(), world, accessors, bufferViews, binBuf,
                        materials, textures, imageToPngIdx, out, triCounter, warnings);
            }
        }
        JsonArray children = arrayOrNull(node, "children");
        if (children != null) {
            for (JsonElement child : children) {
                walkNode(child.getAsInt(), world, nodes, meshes, accessors, bufferViews, binBuf,
                        materials, textures, imageToPngIdx, out, triCounter, warnings, depth + 1);
            }
        }
    }

    private static Matrix4f nodeMatrix(JsonObject node) {
        Matrix4f mat = new Matrix4f();
        JsonArray m = arrayOrNull(node, "matrix");
        if (m != null && m.size() == 16) {
            float[] vals = new float[16];
            for (int i = 0; i < 16; i++) {
                vals[i] = m.get(i).getAsFloat();
            }
            return mat.set(vals);
        }
        JsonArray t = arrayOrNull(node, "translation");
        if (t != null && t.size() == 3) {
            mat.translate(t.get(0).getAsFloat(), t.get(1).getAsFloat(), t.get(2).getAsFloat());
        }
        JsonArray r = arrayOrNull(node, "rotation");
        if (r != null && r.size() == 4) {
            mat.rotate(new Quaternionf(r.get(0).getAsFloat(), r.get(1).getAsFloat(),
                    r.get(2).getAsFloat(), r.get(3).getAsFloat()).normalize());
        }
        JsonArray s = arrayOrNull(node, "scale");
        if (s != null && s.size() == 3) {
            mat.scale(s.get(0).getAsFloat(), s.get(1).getAsFloat(), s.get(2).getAsFloat());
        }
        return mat;
    }

    private static void extractMesh(JsonObject mesh, Matrix4f world, JsonArray accessors, JsonArray bufferViews,
                                    ByteBuffer binBuf, JsonArray materials, JsonArray textures,
                                    Map<Integer, Integer> imageToPngIdx, List<Primitive> out,
                                    int[] triCounter, List<String> warnings) {
        if (accessors == null || bufferViews == null) {
            return;
        }
        JsonArray prims = arrayOrNull(mesh, "primitives");
        if (prims == null) {
            return;
        }
        Matrix4f normalMat = new Matrix4f(world).invert().transpose();
        Vector3f tmpPos = new Vector3f();
        Vector3f tmpNorm = new Vector3f();

        for (JsonElement pEl : prims) {
            JsonObject prim = pEl.getAsJsonObject();
            int mode = intOr(prim, "mode", MODE_TRIANGLES);
            if (mode != MODE_TRIANGLES) {
                warnings.add("Skipping primitive with unsupported mode " + mode + " (only TRIANGLES=4 supported)");
                continue;
            }
            if (prim.has("targets")) {
                warnings.add("Primitive contains morph targets (ignored)");
            }
            JsonObject attrs = prim.has("attributes") ? prim.getAsJsonObject("attributes") : null;
            if (attrs == null || !attrs.has("POSITION")) {
                continue;
            }
            float[] rawPos = readFloatAccessor(accessors, bufferViews, binBuf, attrs.get("POSITION").getAsInt(), "VEC3", 3);
            int vertexCount = rawPos.length / 3;
            if (vertexCount == 0) {
                continue;
            }
            int[] indices;
            if (prim.has("indices")) {
                indices = readIndexAccessor(accessors, bufferViews, binBuf, prim.get("indices").getAsInt(), vertexCount);
            } else {
                indices = new int[vertexCount];
                for (int i = 0; i < vertexCount; i++) {
                    indices[i] = i;
                }
            }
            int tris = indices.length / 3;
            if (tris == 0) {
                continue;
            }
            if (triCounter[0] + tris > MAX_TRIANGLES) {
                throw new IllegalArgumentException("GLB exceeds max triangle count " + MAX_TRIANGLES
                        + " (found " + (triCounter[0] + tris) + ")");
            }
            triCounter[0] += tris;

            float[] positions = new float[rawPos.length];
            for (int v = 0; v < vertexCount; v++) {
                tmpPos.set(rawPos[v * 3], rawPos[v * 3 + 1], rawPos[v * 3 + 2]).mulPosition(world);
                positions[v * 3] = tmpPos.x;
                positions[v * 3 + 1] = tmpPos.y;
                positions[v * 3 + 2] = tmpPos.z;
            }

            float[] normals = new float[vertexCount * 3];
            if (attrs.has("NORMAL")) {
                float[] rawNorm = readFloatAccessor(accessors, bufferViews, binBuf, attrs.get("NORMAL").getAsInt(), "VEC3", 3);
                for (int v = 0; v < Math.min(vertexCount, rawNorm.length / 3); v++) {
                    tmpNorm.set(rawNorm[v * 3], rawNorm[v * 3 + 1], rawNorm[v * 3 + 2]).mulDirection(normalMat);
                    if (tmpNorm.lengthSquared() > 1.0e-8F) {
                        tmpNorm.normalize();
                    } else {
                        tmpNorm.set(0, 1, 0);
                    }
                    normals[v * 3] = tmpNorm.x;
                    normals[v * 3 + 1] = tmpNorm.y;
                    normals[v * 3 + 2] = tmpNorm.z;
                }
            } else {
                // Compute flat face normals when NORMAL attribute is omitted.
                Vector3f e1 = new Vector3f();
                Vector3f e2 = new Vector3f();
                Vector3f fn = new Vector3f();
                for (int t = 0; t < tris; t++) {
                    int i0 = indices[t * 3];
                    int i1 = indices[t * 3 + 1];
                    int i2 = indices[t * 3 + 2];
                    e1.set(positions[i1 * 3] - positions[i0 * 3], positions[i1 * 3 + 1] - positions[i0 * 3 + 1],
                            positions[i1 * 3 + 2] - positions[i0 * 3 + 2]);
                    e2.set(positions[i2 * 3] - positions[i0 * 3], positions[i2 * 3 + 1] - positions[i0 * 3 + 1],
                            positions[i2 * 3 + 2] - positions[i0 * 3 + 2]);
                    e1.cross(e2, fn);
                    if (fn.lengthSquared() > 1.0e-8F) {
                        fn.normalize();
                    } else {
                        fn.set(0, 1, 0);
                    }
                    for (int k = 0; k < 3; k++) {
                        int vi = indices[t * 3 + k];
                        normals[vi * 3] = fn.x;
                        normals[vi * 3 + 1] = fn.y;
                        normals[vi * 3 + 2] = fn.z;
                    }
                }
            }

            float[] uvs = new float[vertexCount * 2];
            if (attrs.has("TEXCOORD_0")) {
                float[] rawUv = readFloatAccessor(accessors, bufferViews, binBuf, attrs.get("TEXCOORD_0").getAsInt(), "VEC2", 2);
                System.arraycopy(rawUv, 0, uvs, 0, Math.min(rawUv.length, uvs.length));
            }

            int baseColorArgb = 0xFFFFFFFF;
            int texIdx = -1;
            if (prim.has("material") && materials != null) {
                int matIdx = prim.get("material").getAsInt();
                if (matIdx >= 0 && matIdx < materials.size()) {
                    JsonObject mat = materials.get(matIdx).getAsJsonObject();
                    JsonObject pbr = mat.has("pbrMetallicRoughness") ? mat.getAsJsonObject("pbrMetallicRoughness") : null;
                    if (pbr != null) {
                        JsonArray factor = arrayOrNull(pbr, "baseColorFactor");
                        if (factor != null && factor.size() == 4) {
                            int r = Math.clamp(Math.round(factor.get(0).getAsFloat() * 255), 0, 255);
                            int g = Math.clamp(Math.round(factor.get(1).getAsFloat() * 255), 0, 255);
                            int b = Math.clamp(Math.round(factor.get(2).getAsFloat() * 255), 0, 255);
                            int a = Math.clamp(Math.round(factor.get(3).getAsFloat() * 255), 0, 255);
                            baseColorArgb = (a << 24) | (r << 16) | (g << 8) | b;
                        }
                        if (pbr.has("baseColorTexture") && textures != null) {
                            int gltfTex = intOr(pbr.getAsJsonObject("baseColorTexture"), "index", -1);
                            if (gltfTex >= 0 && gltfTex < textures.size()) {
                                int srcImg = intOr(textures.get(gltfTex).getAsJsonObject(), "source", -1);
                                Integer pngIdx = imageToPngIdx.get(srcImg);
                                if (pngIdx != null) {
                                    texIdx = pngIdx;
                                }
                            }
                        }
                    }
                }
            }

            int[] trimmedIndices = tris * 3 == indices.length ? indices : java.util.Arrays.copyOf(indices, tris * 3);
            out.add(new Primitive(positions, normals, uvs, trimmedIndices, baseColorArgb, texIdx));
        }
    }

    private static float[] readFloatAccessor(JsonArray accessors, JsonArray bufferViews, ByteBuffer binBuf,
                                             int accIdx, String expectedType, int comps) {
        if (accIdx < 0 || accIdx >= accessors.size()) {
            throw new IllegalArgumentException("GLB accessor index out of bounds: " + accIdx);
        }
        JsonObject acc = accessors.get(accIdx).getAsJsonObject();
        if (intOr(acc, "componentType", -1) != COMPONENT_FLOAT) {
            throw new IllegalArgumentException("GLB accessor " + accIdx + " must be FLOAT (5126)");
        }
        String type = acc.has("type") ? acc.get("type").getAsString() : "";
        if (!expectedType.equals(type)) {
            throw new IllegalArgumentException("GLB accessor " + accIdx + " expected " + expectedType + ", got " + type);
        }
        int count = intOr(acc, "count", 0);
        if (count < 0 || count > MAX_TRIANGLES * 3 * 4) {
            throw new IllegalArgumentException("GLB accessor " + accIdx + " count out of range: " + count);
        }
        int bvIdx = intOr(acc, "bufferView", -1);
        if (bvIdx < 0 || bvIdx >= bufferViews.size()) {
            throw new IllegalArgumentException("GLB bufferView index out of bounds: " + bvIdx);
        }
        JsonObject bv = bufferViews.get(bvIdx).getAsJsonObject();
        int baseOffset = intOr(bv, "byteOffset", 0) + intOr(acc, "byteOffset", 0);
        int elemSize = comps * 4;
        int stride = intOr(bv, "byteStride", elemSize);
        if (stride < elemSize) {
            stride = elemSize;
        }
        float[] result = new float[count * comps];
        for (int i = 0; i < count; i++) {
            int pos = baseOffset + i * stride;
            if (pos < 0 || pos + elemSize > binBuf.limit()) {
                throw new IllegalArgumentException("GLB float accessor " + accIdx + " overflows BIN chunk");
            }
            for (int c = 0; c < comps; c++) {
                float val = binBuf.getFloat(pos + c * 4);
                result[i * comps + c] = Float.isFinite(val) ? val : 0.0F;
            }
        }
        return result;
    }

    private static int[] readIndexAccessor(JsonArray accessors, JsonArray bufferViews, ByteBuffer binBuf,
                                           int accIdx, int vertexCount) {
        if (accIdx < 0 || accIdx >= accessors.size()) {
            throw new IllegalArgumentException("GLB index accessor out of bounds: " + accIdx);
        }
        JsonObject acc = accessors.get(accIdx).getAsJsonObject();
        int compType = intOr(acc, "componentType", -1);
        int compSize = switch (compType) {
            case COMPONENT_UNSIGNED_BYTE -> 1;
            case COMPONENT_UNSIGNED_SHORT -> 2;
            case COMPONENT_UNSIGNED_INT -> 4;
            default -> throw new IllegalArgumentException("Unsupported GLB index componentType: " + compType);
        };
        int count = intOr(acc, "count", 0);
        if (count < 0 || count > MAX_TRIANGLES * 3) {
            throw new IllegalArgumentException("GLB index count exceeds max triangle budget: " + count);
        }
        int bvIdx = intOr(acc, "bufferView", -1);
        if (bvIdx < 0 || bvIdx >= bufferViews.size()) {
            throw new IllegalArgumentException("GLB bufferView index out of bounds: " + bvIdx);
        }
        JsonObject bv = bufferViews.get(bvIdx).getAsJsonObject();
        int baseOffset = intOr(bv, "byteOffset", 0) + intOr(acc, "byteOffset", 0);
        int stride = intOr(bv, "byteStride", compSize);
        if (stride < compSize) {
            stride = compSize;
        }
        int[] indices = new int[count];
        for (int i = 0; i < count; i++) {
            int pos = baseOffset + i * stride;
            if (pos < 0 || pos + compSize > binBuf.limit()) {
                throw new IllegalArgumentException("GLB index accessor overflows BIN chunk");
            }
            int idx = switch (compType) {
                case COMPONENT_UNSIGNED_BYTE -> binBuf.get(pos) & 0xFF;
                case COMPONENT_UNSIGNED_SHORT -> binBuf.getShort(pos) & 0xFFFF;
                case COMPONENT_UNSIGNED_INT -> binBuf.getInt(pos);
                default -> 0;
            };
            if (idx < 0 || idx >= vertexCount) {
                throw new IllegalArgumentException("GLB vertex index out of bounds: " + idx + " >= " + vertexCount);
            }
            indices[i] = idx;
        }
        return indices;
    }

    private static JsonArray arrayOrNull(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonArray() ? obj.getAsJsonArray(key) : null;
    }

    private static int intOr(JsonObject obj, String key, int fallback) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsInt() : fallback;
    }

    private static boolean startsWith(byte[] data, int offset, byte[] prefix) {
        if (offset + prefix.length > data.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (data[offset + i] != prefix[i]) return false;
        }
        return true;
    }

    /** Generates a minimal valid glTF 2.0 binary (.glb) buffer for automated smoke tests. */
    public static byte[] buildSyntheticGlbForTest(int triCount, float translateX) {
        int vertCount = triCount * 3;
        int posBytes = vertCount * 12;
        int normBytes = vertCount * 12;
        int uvBytes = vertCount * 8;
        int idxBytes = vertCount * 2;
        int rawBinLen = posBytes + normBytes + uvBytes + idxBytes;
        int paddedBinLen = (rawBinLen + 3) & ~3;
        ByteBuffer bin = ByteBuffer.allocate(paddedBinLen).order(ByteOrder.LITTLE_ENDIAN);
        for (int t = 0; t < triCount; t++) {
            bin.putFloat(0.0F).putFloat(0.0F).putFloat(0.0F);
            bin.putFloat(1.0F).putFloat(0.0F).putFloat(0.0F);
            bin.putFloat(0.0F).putFloat(1.0F).putFloat(0.0F);
        }
        for (int n = 0; n < vertCount; n++) {
            bin.putFloat(0.0F).putFloat(0.0F).putFloat(1.0F);
        }
        for (int u = 0; u < triCount; u++) {
            bin.putFloat(0.0F).putFloat(0.0F);
            bin.putFloat(1.0F).putFloat(0.0F);
            bin.putFloat(0.0F).putFloat(1.0F);
        }
        for (int k = 0; k < vertCount; k++) {
            bin.putShort((short) k);
        }
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],"
                + "\"nodes\":[{\"mesh\":0,\"translation\":[" + translateX + ",0.0,0.0]}],"
                + "\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorFactor\":[1.0,0.5,0.25,1.0]}}],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1,\"TEXCOORD_0\":2},"
                + "\"indices\":3,\"material\":0}]}],"
                + "\"bufferViews\":["
                + "{\"buffer\":0,\"byteOffset\":0,\"byteLength\":" + posBytes + "},"
                + "{\"buffer\":0,\"byteOffset\":" + posBytes + ",\"byteLength\":" + normBytes + "},"
                + "{\"buffer\":0,\"byteOffset\":" + (posBytes + normBytes) + ",\"byteLength\":" + uvBytes + "},"
                + "{\"buffer\":0,\"byteOffset\":" + (posBytes + normBytes + uvBytes) + ",\"byteLength\":" + idxBytes + "}],"
                + "\"accessors\":["
                + "{\"bufferView\":0,\"componentType\":5126,\"count\":" + vertCount + ",\"type\":\"VEC3\"},"
                + "{\"bufferView\":1,\"componentType\":5126,\"count\":" + vertCount + ",\"type\":\"VEC3\"},"
                + "{\"bufferView\":2,\"componentType\":5126,\"count\":" + vertCount + ",\"type\":\"VEC2\"},"
                + "{\"bufferView\":3,\"componentType\":5123,\"count\":" + vertCount + ",\"type\":\"SCALAR\"}],"
                + "\"buffers\":[{\"byteLength\":" + rawBinLen + "}]}";
        byte[] rawJson = json.getBytes(StandardCharsets.UTF_8);
        int paddedJsonLen = (rawJson.length + 3) & ~3;
        byte[] jsonBytes = java.util.Arrays.copyOf(rawJson, paddedJsonLen);
        for (int i = rawJson.length; i < paddedJsonLen; i++) {
            jsonBytes[i] = ' ';
        }
        byte[] binArr = bin.array();
        int totalLen = 12 + 8 + jsonBytes.length + 8 + binArr.length;
        ByteBuffer glb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
        glb.putInt(GLB_MAGIC).putInt(2).putInt(totalLen);
        glb.putInt(jsonBytes.length).putInt(CHUNK_JSON).put(jsonBytes);
        glb.putInt(binArr.length).putInt(CHUNK_BIN).put(binArr);
        return glb.array();
    }

    /** Generates a minimal GLB with parent-child nodes and NO scenes array for root-deduplication tests. */
    public static byte[] buildSyntheticHierarchyGlbNoScenesForTest(float parentTranslateX, float childTranslateX) {
        int vertCount = 3;
        int posBytes = vertCount * 12;
        int normBytes = vertCount * 12;
        int uvBytes = vertCount * 8;
        int idxBytes = vertCount * 2;
        int rawBinLen = posBytes + normBytes + uvBytes + idxBytes;
        int paddedBinLen = (rawBinLen + 3) & ~3;
        ByteBuffer bin = ByteBuffer.allocate(paddedBinLen).order(ByteOrder.LITTLE_ENDIAN);
        bin.putFloat(0.0F).putFloat(0.0F).putFloat(0.0F);
        bin.putFloat(1.0F).putFloat(0.0F).putFloat(0.0F);
        bin.putFloat(0.0F).putFloat(1.0F).putFloat(0.0F);
        for (int n = 0; n < vertCount; n++) {
            bin.putFloat(0.0F).putFloat(0.0F).putFloat(1.0F);
        }
        bin.putFloat(0.0F).putFloat(0.0F);
        bin.putFloat(1.0F).putFloat(0.0F);
        bin.putFloat(0.0F).putFloat(1.0F);
        for (int k = 0; k < vertCount; k++) {
            bin.putShort((short) k);
        }
        String json = "{\"asset\":{\"version\":\"2.0\"},"
                + "\"nodes\":["
                + "{\"translation\":[" + parentTranslateX + ",0.0,0.0],\"children\":[1]},"
                + "{\"mesh\":0,\"translation\":[" + childTranslateX + ",0.0,0.0]}],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1,\"TEXCOORD_0\":2},\"indices\":3}]}],"
                + "\"bufferViews\":["
                + "{\"buffer\":0,\"byteOffset\":0,\"byteLength\":" + posBytes + "},"
                + "{\"buffer\":0,\"byteOffset\":" + posBytes + ",\"byteLength\":" + normBytes + "},"
                + "{\"buffer\":0,\"byteOffset\":" + (posBytes + normBytes) + ",\"byteLength\":" + uvBytes + "},"
                + "{\"buffer\":0,\"byteOffset\":" + (posBytes + normBytes + uvBytes) + ",\"byteLength\":" + idxBytes + "}],"
                + "\"accessors\":["
                + "{\"bufferView\":0,\"componentType\":5126,\"count\":" + vertCount + ",\"type\":\"VEC3\"},"
                + "{\"bufferView\":1,\"componentType\":5126,\"count\":" + vertCount + ",\"type\":\"VEC3\"},"
                + "{\"bufferView\":2,\"componentType\":5126,\"count\":" + vertCount + ",\"type\":\"VEC2\"},"
                + "{\"bufferView\":3,\"componentType\":5123,\"count\":" + vertCount + ",\"type\":\"SCALAR\"}],"
                + "\"buffers\":[{\"byteLength\":" + rawBinLen + "}]}";
        byte[] rawJson = json.getBytes(StandardCharsets.UTF_8);
        int paddedJsonLen = (rawJson.length + 3) & ~3;
        byte[] jsonBytes = java.util.Arrays.copyOf(rawJson, paddedJsonLen);
        for (int i = rawJson.length; i < paddedJsonLen; i++) {
            jsonBytes[i] = ' ';
        }
        byte[] binArr = bin.array();
        int totalLen = 12 + 8 + jsonBytes.length + 8 + binArr.length;
        ByteBuffer glb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
        glb.putInt(GLB_MAGIC).putInt(2).putInt(totalLen);
        glb.putInt(jsonBytes.length).putInt(CHUNK_JSON).put(jsonBytes);
        glb.putInt(binArr.length).putInt(CHUNK_BIN).put(binArr);
        return glb.array();
    }
}
