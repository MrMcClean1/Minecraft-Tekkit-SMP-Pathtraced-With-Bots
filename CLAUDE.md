# CLAUDE.md (Tekkit SMP 1.12.2 Path Tracer + TekkitBots)

## Irreducible Rules
- Owner: MrMcClean. Never `git push` without explicit owner approval; give push commands instead.
- Ask before downloading external files (name, source, size).
- Game tests run muted in background without stealing focus/mouse; kill only own test PIDs, never all `javaw`. Work on copies of user saves, never originals.
- Keep `TekkitSMP-J25` (Cleanroom Java 25, Vulkan RT) and `TekkitSMP` (Forge Java 8, OpenGL) content mods in step; keep exactly one enabled `tekkitpt-*.jar` per `mods/` folder.
- NVIDIA limits: keep ray calls in `pt_light.glsl` inside existing loops (GL inlining limit), max 8 image units (`Fsr3Bindings`), enumerate Vulkan device extensions on the heap, keep one Streamline Vulkan device per process (`VkBase.kept`). Recompile Vulkan SPIR-V via `glslang-16.6.0` after `pt_light.glsl` / `src/vk/glsl` edits.
- DeepDVC DLLs are blocked on NVIDIA distribution permission; Frame Generation requires a focused window.

## Build & Checks
- Build tracer: `JAVA_HOME` = JDK 25 (`C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot`), `.\gradlew.bat -p pathtracer build -x test -x downloadFernflower --no-daemon`.
- Build bots: `.\gradlew.bat -p bots build -x test --no-daemon` (JDK 25).
- Executable lint (checks em/en dashes, leaks, version sync, FSR3 parity, dead doc refs): `python ..\modpack-repo\tools\repo_lint.py`
