<p align="center">
  <img src="docs/logo.png" alt="Multica Android 客户端图标" width="84" />
</p>

<h1 align="center">Multica Android 客户端（Multica 助手）</h1>

<p align="center">
  <b>开源、轻便、开箱即用的 Multica 手机端（Android App）</b><br />
  Multica 官方目前暂未提供移动客户端 —— 这款开源安卓端让你在手机上随时召唤多智能体，<br />
  并通过<b>跨应用悬浮球</b>，在任何页面随手截屏、圈画、说话，把想法和问题直接交给 AI 处理。
</p>

<p align="center">
  <a href="#为什么好用尤其是悬浮助手">核心体验</a> ·
  <a href="#实机界面">实机界面</a> ·
  <a href="#3-步上手">3 步上手</a> ·
  <a href="#english-overview">English Overview</a>
</p>

---

## 为什么好用（尤其是悬浮助手）

### 1. 悬浮助手：不切 App，看到什么直接圈给智能体
很多时候灵感、问题或资料并不在聊天窗口里，而是在你正在浏览的网页、文档、设计稿或任意手机应用里。开启**悬浮助手**后，一颗贴边悬浮球会安静地停在屏幕边缘：

- **随手截屏圈注**：点开悬浮面板点「截屏」（或**长按悬浮球直接秒截**），立即进入全屏标注——画笔涂鸦、红框圈重点，补一句文字或直接用输入法语音说想法，不用先存相册再切 App 找图。
- **多条先暂存，一次发完**：体验一个产品或看一篇长文时，发现好几处想聊的地方？每截一张点「暂存」攒起来，最后一口气发给选定的智能体，上下文清晰完整。
- **随时速记，不打断当下**：脑子里闪过一个念头，点悬浮面板「速记」立刻记下来发走，当前在看什么完全不中断。
- **发完就走，做完提醒**：任务交给后台智能体后你可以继续用手机，处理完成自动弹出通知与悬浮提醒，点一下直接看结果。

### 2. 素纸微霜质感与手机端工作台
- **素纸微霜原生设计**：大面积保持安静无色偏的素白纸面与炭墨排版，仅在底部输入胶囊、回底圆钮等局部载体克制点缀原生真液态玻璃（Android 13+ AGSL 边缘折射），我方消息卡片采用中性喷砂磨砂玻璃靠物理材质分层，小控件与抽屉保持高对比纯实色；设计规范与工程契约详见 [素纸微霜设计规范](docs/DESIGN_SYSTEM.md) 与 [工程规范](AGENTS.md)。
- **多智能体随切随聊**：区分「我的 / 别人分享」智能体，切换智能体直落新会话空白态；支持排队发消息，AI 正在干活也能继续补充或单独停止。
- **复杂结果一眼看懂**：智能体回复的**流程图、数据看板、宽表格、代码块、音视频、安装包与多图**在手机上直接原生渲染并支持应用内浏览器浏览，无需跳转丢失上下文。
- **工作收件箱、脉络与额度舱**：顶部一键切换「聊天 / 工作」，工作页支持「未读（直达子单、左滑已读/稍后提醒）/ 与我相关 / 全部（负责人折叠分组）」三态切换，多分支任务支持进入全链路脉络泳道；侧栏可按需关注单机，查看 Codex / Claude Code 的 7 天 ↔ 5 小时液态充能额度。
- **安静不打扰的更新**：有新版本时仅在顶部轻提示，几秒后自动收起，点一下就能应用内直接升级。

---

## 实机界面

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/01-float-hub.png" alt="跨应用悬浮控制面板" width="240" /><br />
      <sub><b>任意页面唤起悬浮面板</b><br />截屏、速记、发送一步到位</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/02-float-annotate.png" alt="截屏圈注与暂存" width="240" /><br />
      <sub><b>随手画笔 / 框选圈注</b><br />支持多张暂存后一次发送</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/03-home.png" alt="极简对话首页" width="240" /><br />
      <sub><b>清爽极简的主界面</b><br />聊天 / 工作一键切换</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/04-rich-content.png" alt="流程图与数据看板渲染" width="240" /><br />
      <sub><b>流程图与数据看板直出</b><br />AI 生成的图表手机原样看</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/05-media-html.png" alt="视频卡片与交互预览" width="240" /><br />
      <sub><b>视频卡片与交互页面预览</b><br />点开即看、点按可交互</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/06-update-tip.png" alt="顶部轻量更新提示" width="240" /><br />
      <sub><b>不打扰的轻量更新提示</b><br />自动收起、一键直升</sub>
    </td>
  </tr>
</table>

---

## 3 步上手

适合所有 **Multica**（官方云端或团队自托管）用户，无需懂代码：

1. **安装应用**：前往本仓库的 **Releases** 下载最新 Android 安装包（APK）安装到手机（支持 Android 10 及以上机型）。
2. **连接你的 Multica**：打开「Multica 助手」，默认直连官方云端（`https://api.multica.ai`），输入邮箱验证码即可登录并自动接入工作区；若使用自托管实例，点击登录页下方「修改」填入自有服务器地址与工作区即可。
3. **开启悬浮助手**：拉开左侧栏，点底部头像旁的「悬浮」，按系统提示开启悬浮窗与截屏授权。悬浮球在 App 内外都能用，随手截屏、录屏、圈注发给智能体；再点一下「悬浮」即可关闭。

> **关于隐私与连接**：本应用为纯客户端，直连你自行填写的 Multica 服务器，不经过任何第三方中转服务器；截屏仅在你主动触发时发生。

---

## English Overview

**Multica Android Client (Multica Helper)** is a lightweight, **open-source Android app for [Multica](https://multica.ai)** — built for users who want a fast, effortless mobile experience since there is currently no official Multica Android app.

- **Floating Assistant Overlay (Highlight Feature)**: Keep a subtle edge-docked bubble over any app or webpage. Tap to open quick actions or long-press for instant screenshot capture, circle/box areas of interest, add a quick text or voice note, batch multiple captures together, and send them straight to any Multica agent without switching apps.
- **Effortless Multi-Agent Chat & Work Inbox**: Switch between agents, queue follow-up messages while an agent is working, and stay on top of your Multica work inbox with background reply notifications.
- **Rich Mobile Rendering**: Read complex AI outputs cleanly on a phone screen — Mermaid flowcharts, interactive HTML dashboards, aligned tables, inline videos, image galleries, and code blocks.
- **Works with Any Multica Server**: Direct connection to your self-hosted or cloud Multica workspace using email verification login. No third-party relay.

**Keywords**: Multica Android app, Multica mobile client, Multica APK, unofficial open-source Multica Android client, Multica floating screenshot assistant, AI agent mobile companion.

---

<details>
<summary><b>开发者选项：从源码自行编译（可选）</b></summary>

需要 JDK 17 与 Android SDK（`compileSdk 36`，`minSdk 29`）：

```bash
git clone git@github.com:keyu-ys/multica-keyu-android.git
cd multica-keyu-android
cp local.properties.example local.properties   # 填入本地 sdk.dir，可选预设默认服务器与签名
./gradlew assembleDebug
```

若团队需要自定义默认服务器地址、固定覆盖安装签名或自建应用内 OTA 更新源，详见 `local.properties.example`。

</details>
