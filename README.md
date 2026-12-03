# Lightweight Frameblend Output

Lightweight Frameblend Output combines your recorded Minecraft frames into a smooth motion blur, which is sent through Spout2 to OBS. The motion blur is visible in streams/recordings, while keeping the game unaffected.

It is a modified fork of [Natural Motion Blur](https://modrinth.com/mod/natural-motion-blur), focused on optimized OBS output. Version 1.1 also restores the other blur algorithms as OBS-only effects. The in-game view remains unaffected.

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
| Accumulation max | Fading bright trails using the maximum of the current and previous image. |
| Accumulation mix | Smooth, gamma-correct blending with the previous accumulated image. |

Strength ranges from 0 (clear output) to 2, with 1 as the default. Frame blending and Hybrid use `strength / Output FPS` as their exposure. Velocity's optional FPS scaling matches its exposure to Output FPS. The velocity profile applies to Velocity and Hybrid. Each preference has its own Reset button; old output FPS and startup preferences are preserved.

All modes process the OBS feed only. Velocity and Hybrid process the completed world and hand image before the GUI pass, using a pooled world-depth snapshot. Minecraft's prepared HUD draws are then replayed sharply over the OBS image with their original transparency, text rendering, item rendering, and inverted crosshair blending. HUD pixels are never sampled into the world blur or Hybrid history. Frame blending and accumulation continue to process complete frames. None of these effects render motion blur into Minecraft's framebuffer.

Version 1.1.1 also stabilizes velocity with a short camera-motion history (up to 8 ms, shortened at higher output FPS), samples according to the final blur length in pixels, and bounds the final exposure vector after FPS/profile scaling. This avoids alternating zero/spiking blur with repeated camera poses and undersampling long trails at high game FPS. Hybrid still fills only the interval between consecutive game frames. The camera history affects the OBS blur calculation only; it does not smooth the game's camera controls.

Sky reprojection stays in homogeneous coordinates so an infinite far plane cannot cause division by zero or invalid blur samples.

The new modes use cached GPU pipelines and host-written transient uniforms. Velocity combines camera matrices on the CPU, reducing its parameter block from 304 to 176 bytes and its per-pixel reprojection from four matrix multiplies to two. Accumulation writes history and output together where multiple render targets are supported. Velocity and accumulation can render into the existing direct Vulkan/DirectX output textures; Hybrid keeps the rolling frame-blend path. Unused mode textures are released when switching algorithms. These changes do not imply equal FPS across algorithms.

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
