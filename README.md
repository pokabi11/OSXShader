# OSXShader

Minecraft Java 26.4 drawn directly with Apple Metal, with support for shader packs. Made for Complementary Unbound first.

## Needs
- A Mac with an Apple chip, macOS 15 or newer
- Minecraft 26.4.x, Fabric Loader 0.19.5 or newer, Java 25
- Doesn't run together with Sodium

## Shader packs
Tested on 26.4.1: Complementary Unbound r5.10.1, Complementary Reimagined r5.10.1, BSL v10.1.10, Photon v1.4, MakeUp UltraFast 9.6b.

Packs aren't included. Put their zip files into the `shaderpacks` folder and choose one in Options > Video Settings.

## Speed
Real frames only: the mod doesn't generate frames.

**Mac mini, M6, 32 GB** (window of 1920x955, 16 chunks, 100% resolution, sun shadows every frame, default settings of each pack). Average FPS over 10 seconds, standing still, measured with a build shortly before 1.0.0:

| Pack | Noon | Night | Rain | Nether | End |
|---|---|---|---|---|---|
| Complementary Unbound | 126 | 125 | 103 | 191 | 107 |
| Complementary Reimagined | 131 | 126 | 109 | 190 | 105 |
| BSL | 140 | 143 | 117 | 412 | 253 |
| Photon | 88 | 76 | 74 | 304 | 145 |
| MakeUp UltraFast | 196 | 195 | 125 | 408 | 431 |

**MacBook Pro 16-inch, M1 Pro** (Complementary Reimagined, default settings, window at Minecraft's default size), while playing:

| Lowest | Usual | Highest |
|---|---|---|
| 58 FPS | 90 FPS | 120 FPS |

The two Macs were tested with different window sizes and in different places, so their numbers can't be compared directly.

## Not tested yet
Multiplayer, fullscreen, long sessions, resource packs with PBR textures.

## Build
Needs JDK 25, Python 3 and Apple's command line tools (`xcode-select --install`).

```sh
./gradlew build
python3 tools/onejar.py metal/build/libs/osxshader-1.0.0.jar shaders/build/libs/osxshader-shaders-1.0.0.jar OSXShader-1.0.0+26.4.1.jar
```

- `metal`: drawing on Metal, in Java and a small library in Objective-C
- `shaders`: shader packs, the settings page, and what makes the game itself quicker

Shaders are translated with shaderc and SPIRV-Cross, from the LWJGL libraries that come with Minecraft.

## Licence
GNU Lesser General Public License, version 3 only (LGPL-3.0): [COPYING.LESSER](COPYING.LESSER), which adds to [COPYING](COPYING).

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
