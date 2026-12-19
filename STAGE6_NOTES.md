# Atmosphere Engine — Stage 6

## Implemented in this source update

- Added `VIDEO` source type while preserving existing photo settings.
- Added video import through Android Photo Picker; selected media is copied into the app's private `files/media` directory.
- Added a looping video source layer using `MediaMetadataRetriever`, with frame extraction on a dedicated `HandlerThread` and a 1920 px maximum decoded frame side.
- Added a procedural rain layer (animated rain streaks and small glass droplets) composited over photo/video sources.
- Added rain enable/intensity settings and controls in the Graphics tab.
- Added pause/resume hooks to layers so video frame extraction pauses when the wallpaper engine stops rendering.
- Bumped app version to `0.5.0` / versionCode `7`.

## Important limitations

- Video is currently a compatibility implementation based on periodic `MediaMetadataRetriever` frame extraction (about 10 frames/sec). It is not yet a hardware-decoded MediaCodec/SurfaceTexture pipeline and is not the final high-performance video implementation.
- Rain is the first procedural visual pass. It has moving streaks and small droplet outlines, not physically accurate refraction, fluid simulation, or true glass distortion.
- Turnip is NOT activated by this stage. The existing driver import/validation remains a storage and validation feature. Real Turnip loading requires a Vulkan backend and a compatible in-process driver-loading integration.
- Mali continues to use the system driver. No custom Mali driver installation is implemented.

## Validation performed

- XML resource files parsed successfully.
- All `R.string.*` references found in Kotlin source have matching string resources.
- A full Android Gradle build was not run in this environment. Build and runtime behavior must be checked with GitHub Actions and on the target device before treating this stage as release-ready.

## Apply

Merge the files from `stage6_patch.zip` into the repository root, preserving paths, then commit and push. The full updated project is also supplied as `Atmosphere-Engine-stage6-full.zip`.
