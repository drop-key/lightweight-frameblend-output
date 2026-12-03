# Lightweight Frameblend Output

Lightweight Frameblend Output combines your recorded Minecraft frames into a smooth motion blur, which is sent through Spout2 to OBS. The motion blur is visible in streams/recordings, while keeping the game unaffected.

It is a modified fork of [Natural Motion Blur](https://modrinth.com/mod/natural-motion-blur), focused on optimized OBS output. Velocity and Hybrid are available as OBS-only effects. The in-game view remains unaffected.

Gripes I had with the original mod, were the immense performance trade-offs of using the OBS Output and the fact that you had to manually enable the Spout Output every time you restarted the game.

In comparison to the original project, this fork greatly improved the performance by having reduced blending work via a rolling average, reusing recording textures, publishing frames on a background thread and directly rendering textures into shared output removing an additional image copy. Compatible Vulkan systems can also share output directly with DirectX, bypassing the OpenGL bridge. Performance improvements depend on your hardware, drivers, and game workload.

The menu screen was overhauled and a setting was added to have the Spout2 Output automatically start at game launch.

### OBS blur modes

Open `/frameblend` or `/fbo`, then select the **Motion blur** tab. Click **Blur mode** to cycle between:

| Mode | Effect |
| :--- | :--- |
| Frame blending | Time-weighted exposure using every captured frame; the default mode. |
| Velocity | Camera and depth-based blur, with uniform or weighted sampling. |
| Hybrid | Velocity fills the gaps between source frames, followed by optimized frame blending. |

Strength ranges from 0 (clear output) to 2, with 1 as the default. Frame blending and Hybrid use `strength / Output FPS` as their exposure. Velocity's optional FPS scaling matches its exposure to Output FPS. The velocity profile applies to Velocity and Hybrid. Each preference has its own Reset button; old output FPS and startup preferences are preserved.

All modes process the OBS feed only. Velocity and Hybrid use the original mod's velocity shaders, separate first-person world/camera passes, full-velocity third-person/riding path, rendered camera matrices, original tap counts, jitter, and uniform/weighted profiles. The original deferred pre-entity shader keeps foreground entities out of the first pass using before/after depth snapshots. This allows the passes to run on the OBS target without changing Minecraft's framebuffer. FPS scaling uses Output FPS as the exposure reference.

Minecraft's prepared HUD draws are replayed sharply over the OBS image with their original transparency, text rendering, item rendering, and inverted crosshair blending. HUD pixels are never sampled into the world blur or Hybrid history. Hand protection and safe infinite-sky reprojection are retained.

Saved accumulation configurations migrate to Frame blending while retaining other preferences.

The blur captures the actual world projection after view bobbing, damage shake, and portal effects, and timestamps camera updates before scene extraction. Motion is estimated with a time-weighted fit over one Output FPS interval, using every camera sample in that interval. This prevents repeated high-FPS input poses from alternating zero blur with amplified motion, without changing the original shader kernels or the in-game camera. World changes, large teleports, and long gaps reset the estimate; stopping settles within one output interval.

Cached GPU pipelines, pooled textures, transient uniforms, background publishing, direct Vulkan/DirectX output, and Hybrid's optimized frame blending remain in place. These changes do not imply equal FPS across algorithms.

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

## Requirements and setup

Needs Windows,Fabric Loader, Fabric API, and OBS with the [Spout2 Capture](https://github.com/off-world-live/obs-spout2-plugin) plugin. Mod Menu is not required.

1. Open settings using /frameblend or /fbo.
2. Set the Output FPS the same as your OBS recording FPS.
3. Enable OBS output, then click Save & Done.
4. Add a [Spout2 Capture](https://github.com/off-world-live/obs-spout2-plugin) source in OBS then choose Frameblend Output.

In the FPS setting, the relevant item is the level of the Blur exposure, not the frame rate of Minecraft. This mod supports Minecraft natively using the support for the Vulkan API (disabled by default) supported by Minecraft. This mod is incompatible with the Vulkan Mod.
