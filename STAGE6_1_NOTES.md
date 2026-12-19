# Atmosphere Engine Stage 6.1 — Advanced Rain Shader

## Included
- Replaces the primitive Canvas-only rain layer with an AGSL RuntimeShader path on Android 13+ (API 33+).
- Adds procedural multi-scale diagonal rain streaks, varied glass droplets, rims, highlights and soft shadow cues.
- Keeps a Canvas fallback for Android 8–12 (API 26–32).
- Preserves the existing `RainLayer` API, so no service/UI integration changes are required.

## Honest limitations
- The shader is a procedural transparent overlay. It does not sample the already-rendered photo/video, so it does not yet physically refract or distort the underlying image.
- It does not draw over launcher icons or widgets. Android wallpaper surfaces are behind those UI elements. Doing so requires launcher-specific integration or an explicit overlay with user-granted special access; this patch does not request overlay permission or draw over other apps.
- Turnip/Vulkan is not activated by this patch. It continues to use the current Android Canvas/AGSL rendering path.

## Apply
Copy `app/src/main/java/com/atmosphere/engine/core/RainLayer.kt` into the same path in the project, replacing the existing file. No Gradle dependency changes are required.

## Validation
This patch has not been built with Android Gradle Plugin in this environment. Verify with the repository's GitHub Actions workflow before installing the APK.
