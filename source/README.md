# Source code of NeuroPet 2026.12.30-4

This is the complete source code of `Neurolings.jar` in NeuroPet 2026.12.30-4. The program is under [GPL-3.0](https://github.com/Weiwei1129/NeuroPet/blob/main/LICENSE); there is no warranty.

這裡是 NeuroPet 2026.12.30-4 主程式 `Neurolings.jar` 的完整原始碼，整體以 [GPL-3.0](https://github.com/Weiwei1129/NeuroPet/blob/main/LICENSE) 授權，不提供任何擔保。

## Build / 編譯

You need **JDK 25** and **Maven**. Run `build.bat` (Windows) or `sh build.sh`. It makes `Neurolings.jar` (and runtime dependencies in `target/lib`); put `Neurolings.jar` and the `lib` folder in the NeuroPet folder in place of the old ones.

需要 **JDK 25** 與 **Maven**。執行 `build.bat`（Windows）或 `sh build.sh`，會做出 `Neurolings.jar`（以及 `target/lib` 內的執行相依套件），放進 NeuroPet 資料夾取代原本的就可以執行。

## Linux desktop support (29 December 2026)

This Linux port is a modification of the GPL-3.0 NeuroPet source; existing
engine and asset licence notices remain unchanged.

## Linux developer validation

Use a Java 25 desktop JDK and X11 (or XWayland). To compile and smoke-test with
synthetic sprite artwork, run `sh tests/linux-smoke.sh` from this directory
under a compositor-enabled X11 or XWayland display. The test verifies
ARGB-capable sprites, transparent frames, native input-region transitions and
stable visible geometry. Both modes also run pure monitor-geometry regressions
for uneven stacked displays, side-by-side displays, gaps and reserved areas.
Use `sh tests/linux-smoke.sh --headless` for the launcher and Windows-only
safety guards when no display is available. This does not test GUI rendering.
The tests do not require the release assets, optional downloads or network.
For the optional native Linux status-notifier tray, run
`dbus-run-session -- python3 tests/linux-tray-smoke.py` with dbus-python,
PyGObject and GdkPixbuf installed. This uses an isolated session bus and a
synthetic watcher to validate menu layout, click events and helper shutdown.
The Linux launcher is `package/Start.sh`; see the main README for deployment
and feature limitations.

## What is in here / 內容

| Folder | What | Licence |
|---|---|---|
| `src` | The code written or changed for this project / 本專案新增和改寫的程式碼 | GPL-3.0 |
| `resources` | Lines, translations and tables that go into the jar / 放進 jar 的台詞、翻譯和資料表 | GPL-3.0 |
| `engine` | The engine as it was before our changes / 沒有改過的引擎：[Shimeji-Desktop](https://github.com/DalekCraft2/Shimeji-Desktop/tree/6b5798b2c892dba54a7e9e27b11801d166fe20fa), commit `6b5798b` (JDK 25), DalekCraft2, from Shimeji-ee by Kilkakon and the Shimeji-ee Group, from Shimeji by Yuki Yamada / Group Finity | [LICENSE.txt](engine/LICENSE.txt), [readme.txt](engine/readme.txt) |
| `engine/src/main/java/hqx` | hqx-java | LGPL-3.0 or later, see the files |
| `pom.xml` | Maven dependencies: JNA 5.19.1, Nashorn 15.7, FlatLaf 3.8, Apache Commons Exec 1.6.0, jSystemThemeDetector 3.9.1, OSHI 6.11.1, SLF4J 2.0.20 | their own |
| `package` | `Start.bat` and the voice server, as they are in the package / 安裝包裡的啟動檔和語音程式 | GPL-3.0 |

`resources/heads.tsv`, `neuro_who.bin` and `neuro_singing.txt` are tables of numbers measured from the pictures and the songs. The pictures, the songs, the voice and the models are not part of the program and are not under the GPL: see [授權與來源](https://github.com/Weiwei1129/NeuroPet/blob/main/授權與來源.md).

## What we changed / 我們改了什麼

These files of the engine were changed for NeuroPet in December 2026. The originals are in `engine`, the changed ones in `src`; everything else in `src` is new. 下面這些引擎檔案在 2026 年 12 月改過，原本的在 `engine`，改過的在 `src`；`src` 其他的檔案都是新寫的。

- `com/group_finity/mascot/Main.java`
- `com/group_finity/mascot/Mascot.java`
- `com/group_finity/mascot/NativeFactory.java`
- `com/group_finity/mascot/action/ActionBase.java`
- `com/group_finity/mascot/action/Breed.java`
- `com/group_finity/mascot/action/Fall.java`
- `com/group_finity/mascot/action/Offset.java`
- `com/group_finity/mascot/action/ScanMove.java`
- `com/group_finity/mascot/behavior/UserBehavior.java`
- `com/group_finity/mascot/config/Configuration.java`
- `com/group_finity/mascot/environment/MascotEnvironment.java`
- `com/group_finity/mascot/generic/GenericEnvironment.java`
- `com/group_finity/mascot/generic/GenericTranslucentWindow.java`
- `com/group_finity/mascot/image/ImagePair.java`
- `com/group_finity/mascot/image/ImagePairLoader.java`
- `com/group_finity/mascot/imagesetchooser/ImageSetChooser.java`
- `com/group_finity/mascot/win/WindowsTranslucentWindow.java`

`NeuroExtras.java` uses the activity presets of [web-mascot](https://github.com/CommentOut64/web-mascot) (CommentOut64, GPL-3.0-or-later), which builds on [NeurolingsCE-Qt](https://github.com/qingchenyouforcc/NeurolingsCE-Qt) (qingchenyouforcc), [Shijima-Qt](https://github.com/pixelomer/Shijima-Qt) and [libshijima](https://github.com/pixelomer/libshijima) (pixelomer).

## Other versions / 其他版本

Every full and lite package on the [Releases](https://github.com/Weiwei1129/NeuroPet/releases) page has the source of its own version in its `source` folder; the engine in `engine` is the same for all of them. 每個版本的完整版和輕量版裡，`source` 資料夾都有那一版自己的程式碼；引擎每一版都是這裡的 `engine`。
