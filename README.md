# NeuroPet

**[English](#english)** ・ **[繁體中文](#繁體中文)** ・ **[简体中文](#简体中文)** ・ **[日本語](README.ja.md)**

## English

A desktop pet with Neuro, Evil and Vedal (fan-made, not official).

**[Download the latest version](https://github.com/Weiwei1129/NeuroPet/releases/latest)**

### First install (Windows 10 / 11)

1. Download `NeuroPet_lite.zip` (550 MB) and extract it to a folder. The extractor built into Windows is fine.
2. Open the `NeuroPet` folder and double-click `Start.bat`.
3. In the window that opens the first time, you can press Install to add the small language model (for proper chatting) and the live voice, about 1 GB each. The pet works without them: the recorded lines and the songs have sound.

### Linux (experimental, X11 / XWayland)

The Java desktop pet can be built from source on Linux. It still needs a
Java **8 desktop JDK** (the original animation engine uses Nashorn) and an
X11-capable display. On KDE Plasma/Bazzite use XWayland in your Wayland session
or an X11 session. This does not add a native Wayland surface protocol.

1. Extract the existing NeuroPet Lite package to a folder you can write to,
   retaining its `conf`, `img`, `lib` and other assets. The bundled Windows
   Java runtime is not used.
2. With a Linux Java 8 JDK installed in your home directory, set `JAVA_HOME`
   to that JDK (or put its `bin` on PATH). Build this source tree:
   ```sh
   sh source/build.sh
   cp source/Neurolings.jar source/package/Start.sh /path/to/NeuroPet/
   ```
3. Run `sh /path/to/NeuroPet/Start.sh`. The Linux NeuroPet taskbar window
   opens Settings, chooses pets, summons, pauses and exits. It starts
   minimized. KDE Plasma and other StatusNotifierItem-compatible desktops
   get a native right-click tray menu when Python 3, dbus-python and PyGObject
   (including GdkPixbuf) are available. Otherwise the AWT tray and normal
   taskbar controls remain available where supported.

On immutable Fedora/Bazzite systems, a user-local Linux Java 8 JDK avoids
changing the base OS. Desktop drawing, screen-edge movement and the normal
pet UI use a Linux X11 renderer with per-pixel ARGB transparency,
input-only shapes (so transparent pixels do not block clicks), and true
per-monitor work areas rather than one virtual bounding rectangle. Java 8's
alpha visual is restored after monitor changes. A compositing display with
ARGB support is recommended. Windows-specific features
(application/window awareness and manipulation, screen capture, system-audio
monitoring, Windows-bundled speech/AI installers, encrypted online API-key
storage and automatic updates) are not supported by this port. The optional
local model can be provided by a separately installed Ollama with the URL
and model configured in Settings. Use the recorded-line fallback, and rebuild
the JAR manually for updates. The Linux build and synthetic GUI tests were
run on KDE Plasma/XWayland with uneven stacked monitors; compositor-specific
visual behavior, native Wayland, audio and Windows-specific features remain
experimental or unverified.

**Sing** on Linux uses the FFmpeg 5–8 shared libraries for song playback and
automatic lip-sync analysis. Install your distribution's `libavfilter` and
`libavutil` runtime packages. NeuroPet opens a dialog if the libraries are
unavailable when you try to sing.

### Updating a pet you already have

From v2026.12.29 on, the pet tells you when there is a new version: press "Update now" and it does the rest. You can also look yourself: right-click → Settings → Basics → Check for updates.

To get there from v2026.12.28 or v2026.12.28-2, update by hand one last time: download `NeuroPet_update.zip` (170 MB). The file `README 怎麼更新 How to update.txt` inside has the steps: close the pet, extract the zip, then copy the files into your `NeuroPet` folder and replace the old ones. Your settings, memories and playlists are kept. For older versions, download `NeuroPet_lite.zip`.

### Guides

- [User guide](https://github.com/Weiwei1129/NeuroPet/blob/main/操作說明.txt) (in Chinese): downloading, installing, how to play, updating, troubleshooting
- The official [instrumentals](https://vedal.ai/instrumentals/) of 14 original songs are included: right-click → Sing. They dance and lip-sync, you sing along to the lyrics. To use a version with vocals, put your own mp3 into `songs` as `Neuro - LIFE (Vocals).mp3`: the lip-sync is applied automatically and the lyrics are looked up online
- [Song guide](https://github.com/Weiwei1129/NeuroPet/blob/main/放歌說明.txt) (in Chinese): how to add songs and name the files
- Tutel's own sound: make a folder named `Tuteling` inside `voice` and put short wav, mp3 or m4a files in it. One of them plays each time he makes a sound. Delete the folder to get the squeaks back

### Credits

- Interface illustrations: [ChaosFerret, "Neuro and Evil"](https://www.deviantart.com/chaosferret/art/Neuro-and-Evil-1003510649) (CC BY 3.0); the others were made from Paccha's sprites
- Sprites: [Paccha](https://linktr.ee/paccha_) (Neuron, Eviling, Weuron), [Moneka](https://linktr.ee/monikaphobia) (Tuteling, Vedaling)
- Projects this builds on: [NeurolingsCE-Qt](https://github.com/qingchenyouforcc/NeurolingsCE-Qt) (轻尘呦), [web-mascot](https://github.com/CommentOut64/web-mascot) (CommentOut64), [Shijima-Qt](https://github.com/pixelomer/Shijima-Qt) (pixelomer)
- Engine: [Shimeji-ee](https://kilkakon.com/shimeji) (Kilkakon), [Shimeji](http://www.group-finity.com/Shimeji/) (Group Finity)
- Special thanks to [CommentOut64](https://github.com/CommentOut64) (@comment_out), who made NeoTTS, the voice engine the pet uses, and also helped by uploading to Baidu Netdisk
- Voice: [NeoTTS](https://github.com/CommentOut64/neo-tts) (CommentOut64), [GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS) (RVC-Boss), voice model by XiaoYuanAI
- Weather (only when you switch it on): [Open-Meteo.com](https://open-meteo.com/) (CC BY 4.0), place names from [GeoNames](https://www.geonames.org/)
- Code assistance: Claude (AI assistant by Anthropic)

Full list: [Licence and credits](https://github.com/Weiwei1129/NeuroPet/blob/main/授權與來源.md)

### Licence

- **Code** (written or changed for this project): [GPL-3.0](LICENSE). The complete source, with the engine and how to build it, is in [`source`](source)
- **Sprites** and the pictures derived from them: [CC BY-NC-SA 4.0](licenses/art_CC-BY-NC-SA-4.0.txt), **no commercial use**
- **Illustrations in the windows**: ChaosFerret's are [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/); those made from Paccha's sprites are CC BY-NC-SA 4.0

The package as a whole must not be sold or used commercially. If you pass it on, keep the credits and licence information, and do not present it as an official version. This is an unofficial fan work, not affiliated with Vedal. If something of yours is in here and you want it removed, please open an issue.

---

## 繁體中文

Neuro、Evil 和 Vedal 的桌面寵物（粉絲自製，非官方）。

**[下載最新版](https://github.com/Weiwei1129/NeuroPet/releases/latest)**

### 第一次安裝（Windows 10 / 11）

1. 下載 `NeuroPet_lite.zip`（550 MB），解壓縮到一個資料夾。Windows 內建的解壓縮就可以。
2. 打開 `NeuroPet` 資料夾，點兩下 `Start.bat`。
3. 第一次打開的視窗裡，可以按「安裝」補上小模型（想好好聊天）和即時語音，各約 1 GB。不裝也能玩，錄好的台詞和歌都有聲音。

### 已經有桌寵，只要更新

v2026.12.29 以後，有新版本時桌寵會自己說，按「現在更新」就好。也可以自己看：右鍵 → 設定 → 桌寵基本 →「檢查更新」。

如果你的是 v2026.12.28 或 v2026.12.28-2，要手動更新最後一次：下載 `NeuroPet_update.zip`（170 MB），裡面的「README 怎麼更新」有步驟：關掉桌寵、解壓縮、把檔案貼到原本的 `NeuroPet` 資料夾並取代。設定、記憶和歌單會留著。更早的版本請下載 `NeuroPet_lite.zip`。

### 說明

- [操作說明](https://github.com/Weiwei1129/NeuroPet/blob/main/操作說明.txt)：下載、安裝、怎麼玩、更新、遇到問題
- 裡面有 14 首原創曲的官方[伴奏版](https://vedal.ai/instrumentals/)：右鍵 → 唱歌。牠們跳舞、對嘴，你跟著歌詞唱。想用有人聲的，把自己的 mp3 放進 `songs`，取名 `Neuro - 歌名 (Vocals).mp3`，對嘴檔會自動套用，歌詞會自己上網找
- [放歌說明](https://github.com/Weiwei1129/NeuroPet/blob/main/放歌說明.txt)：怎麼把歌放進去、檔名怎麼取
- 換掉烏龜的聲音：在 `voice` 裡新增 `Tuteling` 資料夾，放進短短的 wav、mp3 或 m4a，每次出聲會隨機放一個。拿掉資料夾就變回啾啾聲

### 致謝

- 介面插圖：[ChaosFerret《Neuro and Evil》](https://www.deviantart.com/chaosferret/art/Neuro-and-Evil-1003510649)（CC BY 3.0），其他由 Paccha 的角色圖改作
- 角色圖：[Paccha](https://linktr.ee/paccha_)（Neuron、Eviling、Weuron）、[Moneka](https://linktr.ee/monikaphobia)（Tuteling、Vedaling）
- 參考的專案：[NeurolingsCE-Qt](https://github.com/qingchenyouforcc/NeurolingsCE-Qt)（轻尘呦）、[web-mascot](https://github.com/CommentOut64/web-mascot)（CommentOut64）、[Shijima-Qt](https://github.com/pixelomer/Shijima-Qt)（pixelomer）
- 引擎：[Shimeji-ee](https://kilkakon.com/shimeji)（Kilkakon）、[Shimeji](http://www.group-finity.com/Shimeji/)（Group Finity）
- 特別感謝 [CommentOut64](https://github.com/CommentOut64)（@comment_out）：開發了桌寵用的 NeoTTS，也幫忙上傳百度網盤
- 語音：[NeoTTS](https://github.com/CommentOut64/neo-tts)（CommentOut64）、[GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS)（RVC-Boss）、聲音模型 XiaoYuanAI
- 天氣（打開才會用）：[Open-Meteo.com](https://open-meteo.com/)（CC BY 4.0），地名來自 [GeoNames](https://www.geonames.org/)
- 程式碼協助：Claude（Anthropic 的 AI 助理）

完整名單：[授權與來源](https://github.com/Weiwei1129/NeuroPet/blob/main/授權與來源.md)

### 授權

- **程式碼**（本專案新增和改寫的）：[GPL-3.0](LICENSE)。完整的原始碼、引擎和編譯方法都在 [`source`](source) 資料夾
- **角色圖**和由它們改畫的圖：[CC BY-NC-SA 4.0](licenses/art_CC-BY-NC-SA-4.0.txt)，**不可商用**
- **視窗裡的插圖**：ChaosFerret 的是 [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/)，由 Paccha 角色圖改作的是 CC BY-NC-SA 4.0

整包不可商用或販售。再發布時請保留作者和授權資訊，不要冒充官方版本。非官方的同人作品，跟 Vedal 沒有關係。如果裡面有你的作品而你想要移除，請開 Issue。

---

## 简体中文

Neuro、Evil 和 Vedal 的桌面宠物（粉丝自制，非官方）。

**[下载最新版](https://github.com/Weiwei1129/NeuroPet/releases/latest)**

### 第一次安装（Windows 10 / 11）

1. 下载 `NeuroPet_lite.zip`（550 MB），解压到一个文件夹。Windows 自带的解压就可以。
2. 打开 `NeuroPet` 文件夹，双击 `Start.bat`。
3. 第一次打开的窗口里，可以按“安装”补上小模型（想好好聊天）和实时语音，各约 1 GB。不装也能玩，录好的台词和歌都有声音。

### 已经有桌宠，只要更新

v2026.12.29 以后，有新版本时桌宠会自己说，按“现在更新”就好。也可以自己看：右键 → 设置 → 桌宠基本 →“检查更新”。

如果你的是 v2026.12.28 或 v2026.12.28-2，要手动更新最后一次：下载 `NeuroPet_update.zip`（170 MB），里面的“README 怎麼更新”有步骤：关掉桌宠、解压、把文件粘贴到原来的 `NeuroPet` 文件夹并替换。设置、记忆和歌单会保留。更早的版本请下载 `NeuroPet_lite.zip`。

### 说明

- [操作说明](https://github.com/Weiwei1129/NeuroPet/blob/main/操作說明.txt)（繁体）：下载、安装、怎么玩、更新、遇到问题
- 里面有 14 首原创曲的官方[伴奏版](https://vedal.ai/instrumentals/)：右键 → 唱歌。它们跳舞、对嘴，你跟着歌词唱。想用有人声的，把自己的 mp3 放进 `songs`，取名 `Neuro - 歌名 (Vocals).mp3`，对嘴档会自动套用，歌词会自己上网找
- [放歌说明](https://github.com/Weiwei1129/NeuroPet/blob/main/放歌說明.txt)（繁体）：怎么把歌放进去、文件名怎么取
- 换掉乌龟的声音：在 `voice` 里新建 `Tuteling` 文件夹，放进短短的 wav、mp3 或 m4a，每次出声会随机放一个。拿掉文件夹就变回啾啾声

### 致谢

- 界面插图：[ChaosFerret《Neuro and Evil》](https://www.deviantart.com/chaosferret/art/Neuro-and-Evil-1003510649)（CC BY 3.0），其他由 Paccha 的角色图改作
- 角色图：[Paccha](https://linktr.ee/paccha_)（Neuron、Eviling、Weuron）、[Moneka](https://linktr.ee/monikaphobia)（Tuteling、Vedaling）
- 参考的项目：[NeurolingsCE-Qt](https://github.com/qingchenyouforcc/NeurolingsCE-Qt)（轻尘呦）、[web-mascot](https://github.com/CommentOut64/web-mascot)（CommentOut64）、[Shijima-Qt](https://github.com/pixelomer/Shijima-Qt)（pixelomer）
- 引擎：[Shimeji-ee](https://kilkakon.com/shimeji)（Kilkakon）、[Shimeji](http://www.group-finity.com/Shimeji/)（Group Finity）
- 特别感谢 [CommentOut64](https://github.com/CommentOut64)（@comment_out）：开发了桌宠用的 NeoTTS，也帮忙上传百度网盘
- 语音：[NeoTTS](https://github.com/CommentOut64/neo-tts)（CommentOut64）、[GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS)（RVC-Boss）、声音模型 XiaoYuanAI
- 天气（打开才会用）：[Open-Meteo.com](https://open-meteo.com/)（CC BY 4.0），地名来自 [GeoNames](https://www.geonames.org/)
- 代码协助：Claude（Anthropic 的 AI 助手）

完整名单：[授权与来源](https://github.com/Weiwei1129/NeuroPet/blob/main/授權與來源.md)

### 授权

- **代码**（本项目新增和改写的）：[GPL-3.0](LICENSE)。完整的源代码、引擎和编译方法都在 [`source`](source) 文件夹
- **角色图**和由它们改画的图：[CC BY-NC-SA 4.0](licenses/art_CC-BY-NC-SA-4.0.txt)，**不可商用**
- **窗口里的插图**：ChaosFerret 的是 [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/)，由 Paccha 角色图改作的是 CC BY-NC-SA 4.0

整包不可商用或贩卖。再发布时请保留作者和授权信息，不要冒充官方版本。非官方的同人作品，跟 Vedal 没有关系。如果里面有你的作品而你想要移除，请开 Issue。
