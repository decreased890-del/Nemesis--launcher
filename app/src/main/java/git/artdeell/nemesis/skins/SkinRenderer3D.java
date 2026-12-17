package git.artdeell.nemesis.skins;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * Soft-shaded voxel render of a skin texture: the classic in-game 3/4 view, drawn on a 2D canvas
 * so it works everywhere the launcher shows a skin, with crisp nearest-neighbor pixels.
 *
 * <p>Six boxes (head, body, two arms, two legs) plus the second layer (hat, jacket, sleeves and
 * pants) are texture-mapped quad by quad. Faces that point away from the camera are skipped and
 * the rest are painted far-to-near; each face is drawn through a perspective matrix with a
 * multiply color filter, so the texture alpha and the face lighting both come out right.</p>
 */
public final class SkinRenderer3D {

    private SkinRenderer3D() {
    }

    /** One textured quad of one box face. */
    private static class Face {
        /** True for the cape's two faces, whose texture is a cape layout and not a skin's. */
        final boolean isCape;
        final float[] p00 = new float[3];
        final float[] p10 = new float[3];
        final float[] p11 = new float[3];
        final float[] p01 = new float[3];
        final float[] normal = new float[3];
        final float u0, v0, u1, v1;

        Face(float[] a, float[] b, float[] c, float[] d,
             float u0, float v0, float u1, float v1,
             float nx, float ny, float nz) {
            this(a, b, c, d, u0, v0, u1, v1, nx, ny, nz, false);
        }

        Face(float[] a, float[] b, float[] c, float[] d,
             float u0, float v0, float u1, float v1,
             float nx, float ny, float nz, boolean isCape) {
            this.isCape = isCape;
            p00[0] = a[0]; p00[1] = a[1]; p00[2] = a[2];
            p10[0] = b[0]; p10[1] = b[1]; p10[2] = b[2];
            p11[0] = c[0]; p11[1] = c[1]; p11[2] = c[2];
            p01[0] = d[0]; p01[1] = d[1]; p01[2] = d[2];
            normal[0] = nx; normal[1] = ny; normal[2] = nz;
            this.u0 = u0; this.v0 = v0; this.u1 = u1; this.v1 = v1;
        }
    }

    /**
     * Renders the skin at the given pixel height (width follows the portrait aspect) in the
     * classic 3/4 view. Returns null when the texture is not a skin at all.
     */
    public static Bitmap render(Bitmap texture, int heightPx) {
        return render(texture, null, heightPx, 0.62f);
    }

    /** The same figure turned by {@code yaw} radians around its middle, for a preview that turns. */
    public static Bitmap render(Bitmap texture, int heightPx, float yaw) {
        return render(texture, null, heightPx, yaw);
    }

    /**
     * The figure wearing {@code cape} (a 64x32-layout cape, null for none), turned by {@code yaw}
     * radians. The cape hangs from the shoulders behind the body, as the game draws it.
     */
    public static Bitmap render(Bitmap texture, Bitmap cape, int heightPx, float yaw) {
        if (!SkinRenderer.isValidSkin(texture) || heightPx <= 16) return null;
        int widthPx = Math.max(1, Math.round(heightPx * 0.72f));
        boolean legacy = texture.getHeight() == texture.getWidth() / 2;
        boolean slim = SkinRenderer.isSlim(texture);
        int arm = slim ? 3 : 4;

        java.util.List<Face> faces = new java.util.ArrayList<>();
        // Head (8x8x8 at y 24..32) + hat layer inflated by 0.5
        addBox(faces, -4, 4, 24, 32, -4, 4, uv(8, 8, 16, 16), uv(24, 8, 32, 16),
                uv(8, 0, 16, 8), uv(16, 0, 24, 8), uv(0, 8, 8, 16), uv(16, 8, 24, 16));
        addInflatedBox(faces, -4, 4, 24, 32, -4, 4, 0.5f,
                uv(40, 8, 48, 16), uv(56, 8, 64, 16), uv(40, 0, 48, 8), uv(48, 0, 56, 8),
                uv(32, 8, 40, 16), uv(48, 8, 56, 16));
        // Body (8x12x4 at y 12..24) + jacket layer
        addBox(faces, -4, 4, 12, 24, -2, 2, uv(20, 20, 28, 32), uv(32, 20, 40, 32),
                uv(20, 16, 28, 20), uv(28, 16, 36, 20), uv(16, 20, 20, 32), uv(28, 20, 32, 32));
        if (!legacy) {
            addInflatedBox(faces, -4, 4, 12, 24, -2, 2, 0.25f,
                    uv(20, 36, 28, 48), uv(32, 36, 40, 48), uv(20, 32, 28, 36), uv(28, 32, 36, 36),
                    uv(16, 36, 20, 48), uv(28, 36, 32, 48));
        }
        // Right arm (4 or 3 wide) + sleeve
        float armX0 = -4 - arm;
        addBox(faces, armX0, -4, 12, 24, -2, 2,
                uv(44, 20, 44 + arm, 32), uv(44 + 2 * arm, 20, 44 + 3 * arm, 32),
                uv(44, 16, 44 + arm, 20), uv(44 + arm, 16, 44 + 2 * arm, 20),
                uv(40, 20, 44, 32), uv(44 + arm, 20, 44 + 2 * arm, 32));
        if (!legacy) {
            addInflatedBox(faces, armX0, -4, 12, 24, -2, 2, 0.25f,
                    uv(44, 36, 44 + arm, 48), uv(44 + 2 * arm, 36, 44 + 3 * arm, 48),
                    uv(44, 32, 44 + arm, 36), uv(44 + arm, 32, 44 + 2 * arm, 36),
                    uv(40, 36, 44, 48), uv(44 + arm, 36, 44 + 2 * arm, 48));
        }
        // Left arm + sleeve (classic skins mirror the right arm texture)
        float[][] leftArm = legacy
                ? new float[][]{uv(44, 20, 44 + arm, 32), uv(44 + 2 * arm, 20, 44 + 3 * arm, 32),
                              uv(44, 16, 44 + arm, 20), uv(44 + arm, 16, 44 + 2 * arm, 20),
                              uv(40, 20, 44, 32), uv(44 + arm, 20, 44 + 2 * arm, 32)}
                : new float[][]{uv(36, 52, 36 + arm, 64), uv(36 + 2 * arm, 52, 36 + 3 * arm, 64),
                              uv(36, 48, 36 + arm, 52), uv(36 + arm, 48, 36 + 2 * arm, 52),
                              uv(32, 52, 36, 64), uv(36 + arm, 52, 36 + 2 * arm, 64)};
        addBox(faces, 4, 4 + arm, 12, 24, -2, 2,
                leftArm[0], leftArm[1], leftArm[2], leftArm[3], leftArm[4], leftArm[5]);
        if (!legacy) {
            addInflatedBox(faces, 4, 4 + arm, 12, 24, -2, 2, 0.25f,
                    uv(52, 52, 52 + arm, 64), uv(52 + 2 * arm, 52, 52 + 3 * arm, 64),
                    uv(52, 48, 52 + arm, 52), uv(52 + arm, 48, 52 + 2 * arm, 52),
                    uv(48, 52, 52, 64), uv(52 + arm, 52, 52 + 2 * arm, 64));
        }
        // Right leg + pants (classic skins use the right leg texture on both)
        addBox(faces, -4, 0, 0, 12, -2, 2, uv(4, 20, 8, 32), uv(12, 20, 16, 32),
                uv(4, 16, 8, 20), uv(8, 16, 12, 20), uv(0, 20, 4, 32), uv(8, 20, 12, 32));
        if (!legacy) {
            addInflatedBox(faces, -4, 0, 0, 12, -2, 2, 0.25f,
                    uv(4, 36, 8, 48), uv(12, 36, 16, 48), uv(4, 32, 8, 36), uv(8, 32, 12, 36),
                    uv(0, 36, 4, 48), uv(8, 36, 12, 48));
        }
        // Left leg + pants (classic skins reuse the right leg texture)
        float[][] leftLeg = legacy
                ? new float[][]{uv(4, 20, 8, 32), uv(12, 20, 16, 32), uv(4, 16, 8, 20),
                              uv(8, 16, 12, 20), uv(0, 20, 4, 32), uv(8, 20, 12, 32)}
                : new float[][]{uv(20, 52, 24, 64), uv(28, 52, 32, 64), uv(20, 48, 24, 52),
                              uv(24, 48, 28, 52), uv(16, 52, 20, 64), uv(24, 52, 28, 64)};
        addBox(faces, 0, 4, 0, 12, -2, 2,
                leftLeg[0], leftLeg[1], leftLeg[2], leftLeg[3], leftLeg[4], leftLeg[5]);
        if (!legacy) {
            addInflatedBox(faces, 0, 4, 0, 12, -2, 2, 0.25f,
                    uv(4, 52, 8, 64), uv(12, 52, 16, 64), uv(4, 48, 8, 52), uv(8, 48, 12, 52),
                    uv(0, 52, 4, 64), uv(8, 52, 12, 64));
        }

        // The cape: one flat sheet behind the body, from the shoulders down. Its outward face
        // is what the player sees from behind, so that is the sheet's first texture region.
        if (cape != null) {
            // A cape's layout is the 64x32 one, scaled: its outward face is the first 22x17
            // of it, the face against the body the next.
            addSheet(faces, -4f, 4f, 8f, 24f, -2.6f, uv(0, 0, 22, 17), uv(22, 0, 44, 17));
        }

        // Camera: the given turn around the vertical axis, slightly above, figure centered.
        float targetY = 16f;
        float elevation = 0.13f;     // looking down a bit
        float distance = 100f;
        float camX = (float) (Math.sin(yaw) * Math.cos(elevation) * distance);
        float camY = targetY + (float) (Math.sin(elevation) * distance);
        float camZ = (float) (Math.cos(yaw) * Math.cos(elevation) * distance);
        // Camera basis
        float[] forward = normalize(-camX, targetY - camY, -camZ);
        float[] right = normalize(-forward[2], 0f, forward[0]); // cross(forward, (0,1,0))
        float[] up = cross(right, forward);

        // Project with a trial focal of 1 to learn the figure's bounds, then fit the canvas.
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (Face face : faces) {
            float[][] corners = {face.p00, face.p10, face.p11, face.p01};
            for (float[] corner : corners) {
                float dx = corner[0] - camX, dy = corner[1] - camY, dz = corner[2] - camZ;
                float x = dot(dx, dy, dz, right);
                float y = dot(dx, dy, dz, up);
                float z = dot(dx, dy, dz, forward);
                float px = x / z, py = y / z;
                if (px < minX) minX = px;
                if (px > maxX) maxX = px;
                if (py < minY) minY = py;
                if (py > maxY) maxY = py;
            }
        }
        float spanX = (maxX - minX);
        float spanY = (maxY - minY);
        if (spanX <= 0f || spanY <= 0f) return null;
        // Render at 2x and downscale so the quad edges come out anti-aliased instead of
        // stair-stepped; that is most of what makes the small cards look low resolution.
        int supersample = 2;
        float focal = Math.min(widthPx * 0.88f / spanX, heightPx * 0.86f / spanY) * supersample;
        float cx = widthPx * 0.5f * supersample - ((minX + maxX) * 0.5f) * focal;
        float cy = heightPx * 0.5f * supersample + ((minY + maxY) * 0.5f) * focal;

        int renderWidth = widthPx * supersample;
        int renderHeight = heightPx * supersample;
        Bitmap internal = Bitmap.createBitmap(renderWidth, renderHeight, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(internal);
        // Light from the upper front-left
        float[] light = normalize(-0.45f, 0.8f, 0.6f);

        // Sort far to near (painter's algorithm) on camera-space depth
        java.util.List<Face> order = new java.util.ArrayList<>(faces);
        final float[] camPos = {camX, camY, camZ};
        order.sort((a, b) -> Float.compare(faceDepth(b, camPos, forward), faceDepth(a, camPos, forward)));

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setFilterBitmap(true);
        Matrix matrix = new Matrix();
        Path clip = new Path();
        float scale = texture.getWidth() / 64f;
        float capeScaleU = cape == null ? 1f : cape.getWidth() / 64f;
        float capeScaleV = cape == null ? 1f : cape.getHeight() / 32f;
        for (Face face : order) {
            // Cull faces pointing away from the camera; dot(normal, face - camera) < 0 means
            // the face normal points toward the camera, i.e. it is visible. The old test was
            // inverted, so the renderer drew the far-side faces and hid the front — skins
            // looked inside-out.
            float fcx = (face.p00[0] + face.p11[0]) * 0.5f - camX;
            float fcy = (face.p00[1] + face.p11[1]) * 0.5f - camY;
            float fcz = (face.p00[2] + face.p11[2]) * 0.5f - camZ;
            if (face.normal[0] * fcx + face.normal[1] * fcy + face.normal[2] * fcz >= 0) continue;
            float[][] corners = {face.p00, face.p10, face.p11, face.p01};
            float[] quad = new float[8];
            boolean degenerate = false;
            for (int i = 0; i < 4; i++) {
                float dx = corners[i][0] - camX, dy = corners[i][1] - camY, dz = corners[i][2] - camZ;
                float z = dot(dx, dy, dz, forward);
                if (z <= 1f) { degenerate = true; break; }
                quad[i * 2] = cx + dot(dx, dy, dz, right) * focal / z;
                quad[i * 2 + 1] = cy - dot(dx, dy, dz, up) * focal / z;
            }
            if (degenerate) continue;
            float lightDot = face.normal[0] * light[0] + face.normal[1] * light[1] + face.normal[2] * light[2];
            float brightness = 0.78f + 0.22f * Math.max(0f, lightDot);

            clip.reset();
            clip.moveTo(quad[0], quad[1]);
            clip.lineTo(quad[2], quad[3]);
            clip.lineTo(quad[4], quad[5]);
            clip.lineTo(quad[6], quad[7]);
            clip.close();
            canvas.save();
            canvas.clipPath(clip);
            float su = face.isCape ? capeScaleU : scale;
            float sv = face.isCape ? capeScaleV : scale;
            float[] src = {face.u0 * su, face.v0 * sv, face.u1 * su, face.v0 * sv,
                    face.u1 * su, face.v1 * sv, face.u0 * su, face.v1 * sv};
            matrix.reset();
            if (matrix.setPolyToPoly(src, 0, quad, 0, 4)) {
                ColorMatrix colorMatrix = new ColorMatrix(new float[]{
                        brightness, 0, 0, 0, 0,
                        0, brightness, 0, 0, 0,
                        0, 0, brightness, 0, 0,
                        0, 0, 0, 1, 0});
                paint.setColorFilter(new ColorMatrixColorFilter(colorMatrix));
                canvas.concat(matrix);
                canvas.drawBitmap(texture, 0, 0, paint);
                paint.setColorFilter(null);
            }
            canvas.restore();
        }
        Bitmap output = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
        Paint downscale = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        new Canvas(output).drawBitmap(internal, null,
                new android.graphics.RectF(0f, 0f, widthPx, heightPx), downscale);
        internal.recycle();
        return output;
    }

    private static float[] uv(int u0, int v0, int u1, int v1) {
        return new float[]{u0, v0, u1, v1};
    }

    /** Adds the six faces of an axis-aligned box with the given per-face UVs (in 64-space). */
    private static void addBox(java.util.List<Face> faces,
                               float x0, float x1, float y0, float y1, float z0, float z1,
                               float[] front, float[] back, float[] top, float[] bottom,
                               float[] right, float[] left) {
        float[][][] box = {
                {{x0, y1, z1}, {x1, y1, z1}, {x1, y0, z1}, {x0, y0, z1}}, // front (+z)
                {{x1, y1, z0}, {x0, y1, z0}, {x0, y0, z0}, {x1, y0, z0}}, // back (-z)
                {{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}}, // top (+y)
                {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}}, // bottom (-y)
                {{x0, y1, z0}, {x0, y1, z1}, {x0, y0, z1}, {x0, y0, z0}}, // right (west, -x)
                {{x1, y1, z1}, {x1, y1, z0}, {x1, y0, z0}, {x1, y0, z1}}, // left (east, +x)
        };
        float[][] uvs = {front, back, top, bottom, right, left};
        float[][] normals = {{0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}, {-1, 0, 0}, {1, 0, 0}};
        for (int i = 0; i < 6; i++) {
            faces.add(new Face(box[i][0], box[i][1], box[i][2], box[i][3],
                    uvs[i][0], uvs[i][1], uvs[i][2], uvs[i][3],
                    normals[i][0], normals[i][1], normals[i][2]));
        }
    }

    /**
     * A flat sheet standing along the x axis at {@code z}, from {@code y0} up to {@code y1}: two
     * faces, one looking away from the body ({@code outer}) and one looking at it ({@code inner}).
     * The cape is such a sheet.
     */
    private static void addSheet(java.util.List<Face> faces,
                                 float x0, float x1, float y0, float y1, float z,
                                 float[] outer, float[] inner) {
        faces.add(new Face(
                new float[]{x0, y1, z}, new float[]{x1, y1, z},
                new float[]{x1, y0, z}, new float[]{x0, y0, z},
                outer[0], outer[1], outer[2], outer[3],
                0f, 0f, -1f, true));
        faces.add(new Face(
                new float[]{x1, y1, z}, new float[]{x0, y1, z},
                new float[]{x0, y0, z}, new float[]{x1, y0, z},
                inner[0], inner[1], inner[2], inner[3],
                0f, 0f, 1f, true));
    }

    /** Second layer: like addBox but each face grows outward by {@code inflate} units. */
    private static void addInflatedBox(java.util.List<Face> faces,
                                       float x0, float x1, float y0, float y1, float z0, float z1,
                                       float inflate,
                                       float[] front, float[] back, float[] top, float[] bottom,
                                       float[] right, float[] left) {
        addBox(faces, x0 - inflate, x1 + inflate, y0 - inflate, y1 + inflate,
                z0 - inflate, z1 + inflate, front, back, top, bottom, right, left);
    }

    private static float faceDepth(Face face, float[] camPos, float[] forward) {
        float cx = (face.p00[0] + face.p10[0] + face.p11[0] + face.p01[0]) * 0.25f - camPos[0];
        float cy = (face.p00[1] + face.p10[1] + face.p11[1] + face.p01[1]) * 0.25f - camPos[1];
        float cz = (face.p00[2] + face.p10[2] + face.p11[2] + face.p01[2]) * 0.25f - camPos[2];
        return cx * forward[0] + cy * forward[1] + cz * forward[2];
    }

    private static float dot(float x, float y, float z, float[] v) {
        return x * v[0] + y * v[1] + z * v[2];
    }

    private static float[] normalize(float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length == 0f) return new float[]{0f, 1f, 0f};
        return new float[]{x / length, y / length, z / length};
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]};
    }
}
