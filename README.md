# Lightweight Frameblend Output

Lightweight Frameblend Output combines your recorded Minecraft frames into a smooth motion blur, which is sent through Spout2 to OBS. The motion blur is visible in streams/recordings, while keeping the game unaffected.

It is a modified fork of [Natural Motion Blur](https://modrinth.com/mod/natural-motion-blur), focused on optimized OBS output. Velocity and Hybrid are available as OBS-only effects. The in-game view remains unaffected.

Gripes I had with the original mod, were the immense performance trade-offs of using the OBS Output and the fact that you had to manually enable the Spout Output every time you restarted the game.

In comparison to the original project, this fork greatly improved the performance by having reduced blending work via a rolling average, reusing recording textures, publishing frames on a background thread and directly rendering textures into shared output removing an additional image copy. Compatible Vulkan systems can also share output directly with DirectX, bypassing the OpenGL bridge. Performance improvements depend on your hardware, drivers, and game workload.

The menu screen was overhauled and a setting was added to have the Spout2 Output automatically start at game launch.

### OBS blur modes

Open `/frameblend` or `/fbo`, then select the **Motion blur** tab.

| Mode | Effect |
| :--- | :--- |
| Frame blending | Optimized time-weighted exposure using every captured frame; the default mode. |
| Velocity | Original velocity passes, followed by frame blending for OBS, as in the upstream recording path. |
| Hybrid | Original hybrid velocity filler, followed by optimized frame blending. |

Velocity uses the upstream shaders and JSON post chains without changes beyond the asset namespace. On Vulkan, standard resources use a cached direct shader path with submission-owned GPU-local uniforms, a reusable scratch image, and an exact image copy in place of the identity blit. A derived shader can share repeated color fetches when a conservative footprint check proves the original taps all sample the same texel. Weighted kernels retain every original jitter, weight and accumulation operation. The original shaders remain available for other cases. OpenGL, modified resource-pack definitions, shader packs, incompatible targets, or initialization failures retain the original post-chain path. Camera matrices, per-frame timing, uniform/weighted profiles, sample counts, and display-refresh FPS scaling follow the original implementation. The first-person pre pass runs before solid entities; the post pass runs at the end of world rendering before the hand. Third-person/riding uses the original single pre-entity pass. Iris uses the original deferred pre-entity path.

Velocity and Hybrid render a separate OBS world view so these original passes can run at their original locations while the game stays sharp. Hands, screen effects, post effects, outlines, and the HUD are rendered over the appropriate view. On Vulkan, entity and block-entity draw preparation is shared between the two views, and redundant attachment initialization copies are omitted on the standard world renderer. Stable, fully visible terrain and the sky are shared between the game and OBS views. The original pre-entity shader reads the sharp terrain image and writes directly into the separate OBS target; entities, translucent terrain, weather and later effects retain their original ordering. Terrain preparation is also shared. Geometry changes and chunk fade-in automatically select a full render for that frame. Renderers such as Sodium/Polydium that do not provide vanilla visibility observations also retain the full-render path; the shader and entity-preparation optimizations remain available. The cached sky renderer is routed to the correct destination for each view. All original blur stages and visible geometry are preserved. This extra world render can still increase the cost of Velocity and Hybrid. Frame blending keeps its existing optimized capture path.

The original OBS recording path frame-blends completed source frames even when Velocity is selected. This output blending is preserved using the optimized rolling exposure and a fixed `1 / Output FPS` recording window for Velocity and Hybrid. Frame blending mode uses `strength / Output FPS`. Strength 0 gives clear output. The original velocity scaling uses the display refresh rate; Output FPS controls the recording exposure.

There is no custom camera-motion filter, fitted velocity, modified projection capture, final-vector clamp, or pixel-based tap count. Accumulation modes remain removed; saved accumulation preferences migrate to Frame blending.

Each setting has its own Reset button. Startup/output preferences and the optimized Spout transports are retained.

### Performance

Development testing used an **RTX 4070 SUPER**, **1920×1080**, **Vulkan**, and **60 FPS OBS output**.

| Test | [Natural Motion Blur](https://modrinth.com/mod/natural-motion-blur) | [Lightweight Frameblend Output](https://modrinth.com/mod/frameblend-output) | Approximate improvement |
| :--- | ---: | ---: | ---: |
| Frame-blended OBS Output | 900–1200 FPS | 1600–1700 FPS | 1.3–1.9× |

*About 1900-2100 FPS without OBS Output.*

These are historical frame-blending measurements. The restored 1.1 modes have not been benchmarked in-game on this setup.

### Optimizations

| Area | Before optimization | Optimized approach |
| :--- | :--- | :--- |
| Frame blending | Repeatedly blend the full frame history | Update a rolling average |
| Average-buffer bandwidth | 16 bytes per pixel | 12 bytes per pixel — 25% less |
| Output copies | Separate copy into the shared image | Render directly into shared images during normal gameplay |
| Publishing | Sender work could stall rendering | Background publishing with nonblocking completion checks |
| Vulkan transport | Vulkan → OpenGL → DirectX | Vulkan → DirectX on compatible systems |
| Velocity / Hybrid draw preparation | Submit and prepare entity geometry for each view | Reuse the prepared draws for both views |
| Velocity shader setup | Build a frame graph and upload a device-local uniform buffer per pass | Cached pipeline and submission-owned host-written uniforms |
| Velocity identity blit | Fullscreen shader draw | Exact same-format GPU image copy |
| Backend detection | Repeated reflection and string processing | Cache the result for the active graphics device |
| Velocity world view | Redraw sky and opaque terrain for OBS | Share the stable same-frame terrain and sky, with a full-render fallback during geometry changes/fades |
| Velocity pre-pass copies | Copy terrain into OBS, blur into scratch, copy back | Read sharp terrain and write blurred color directly into the separate OBS target |
| Repeated same-texel taps | Re-fetch and gamma-convert an identical color | Conservative footprint check; share redundant fetch/conversion work without changing the weighted kernel |

## Requirements and setup

Needs Windows,Fabric Loader, Fabric API, and OBS with the [Spout2 Capture](https://github.com/off-world-live/obs-spout2-plugin) plugin. Mod Menu is not required.

1. Open settings using /frameblend or /fbo.
2. Set the Output FPS the same as your OBS recording FPS.
3. Enable OBS output, then click Save & Done.
4. Add a [Spout2 Capture](https://github.com/off-world-live/obs-spout2-plugin) source in OBS then choose Frameblend Output.

In the FPS setting, the relevant item is the level of the Blur exposure, not the frame rate of Minecraft. This mod supports Minecraft natively using the support for the Vulkan API (disabled by default) supported by Minecraft. This mod is incompatible with the Vulkan Mod.
