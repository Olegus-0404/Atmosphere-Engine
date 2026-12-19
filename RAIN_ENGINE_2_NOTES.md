# Atmosphere Engine v0.5.1 — Rain Engine 2.0

## Changes
- Reworked `RainLayer.kt` with a multi-plane procedural rain shader for Android 13+ (AGSL / RuntimeShader).
- Replaced uniform oval beads with irregular tapered water-drop shapes, curved specular highlights, meniscus/rim lighting, inner shading and narrow rivulets.
- Added separate distant, middle and near rain planes with different apparent scale and speed.
- Reworked the Android 8–12 Canvas fallback to draw asymmetric teardrop paths, shaded beads and tapered trails instead of the previous plain line/oval treatment.
- Kept the existing `Layer` API and `setIntensity()` entry point; no new dependencies or manifest permissions.

## Important limitations
- This is still a procedural wet-glass overlay. It does not sample the wallpaper/video frame, so it cannot yet physically refract or distort the actual image underneath each drop. That requires an off-screen source texture and a compositor change.
- It does not draw over launcher icons or widgets. That is a separate Android overlay feature with explicit user-granted special access and touch pass-through handling.
- `VideoLayer.kt` is unchanged and still uses MediaMetadataRetriever frame sampling. This patch does not fix the low-FPS video playback issue.
- No Android Gradle build was run in this environment. Validate with GitHub Actions before installing.
