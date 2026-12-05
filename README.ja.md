<h1 align="center">Radikall</h1>

<p align="center">
  <img src=".github/assets/logo3.png" alt="Radikall logo" width="260" />
</p>

<p align="center">
  Windows・Android・Web（iPhone / Mac）向けの日本のラジオクライアント。世界中どこからでも全 Radiko 局を聴けて、過去7日間の番組はタイムフリーで聴き直せます。
</p>

<p align="center">
  <a href="https://baudstudio.com">baudstudio.com</a>
</p>

<p align="center">
  <a href="README.md">English</a> | <a href="README.zh-CN.md">简体中文</a> | <a href="README.zh-TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.ko.md">한국어</a>
</p>

## はじめに

山下達郎の楽天カード サンデー・ソングブックをもっと快適に聴きたくて、このアプリを作りました。もうすぐ夏ですね。Big Wave を聴く季節です。

ついでに言わせてもらえれば、Claude は本当にケチです。使用量の上限があっという間に消えていきます。

### 2026.12.05 アップデート（1.0.2）

ついにタイムフリーに対応しました。日曜の午後に聴き逃したサンデー・ソングブックも、1週間以内なら追いつけます。聴きたい曲から直接再生することもできます。ついでに検索、お気に入り、放送開始のお知らせも加えました。新しいバージョンを初めて開くと、新機能の場所を短いガイドで案内します。

### 2026.11.15 アップデート（1.0.1）

1.0.0 から 1.0.1 へ、数字はほんの少ししか変わっていませんが、実はとても大きなアップデートです。UI から低レイヤーのネットワークのバグまで、ほぼすべてを塗り直しました。いや、むしろ一度壊してリフォームし直した、と言ったほうがいいかもしれません。すっかり冬ですね。クリスマスとお正月の過ごし方、もう決まりましたか？

## スクリーンショット

<table>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/home.webp" width="260" alt="ホーム" /><br /><sub>ホーム：全国の放送局と放送中の番組</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/player.webp" width="260" alt="再生画面" /><br /><sub>再生画面：青はライブ</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/replay.webp" width="260" alt="タイムフリー" /><br /><sub>タイムフリー：赤いステージ、シークバーはドラッグ可能</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/log.webp" width="260" alt="放送ログ" /><br /><sub>放送ログ：どの曲からでも再生</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/schedule.webp" width="260" alt="番組表" /><br /><sub>番組表</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/search.webp" width="260" alt="検索" /><br /><sub>検索：「sunday songbook」でサンデー・ソングブックが見つかる</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/detail.webp" width="260" alt="番組詳細" /><br /><sub>番組詳細：タイムフリー、毎週のお知らせ、お気に入り</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/library.webp" width="260" alt="マイ" /><br /><sub>マイ：お気に入り、お知らせ、履歴</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/welcome.webp" width="260" alt="新機能ガイド" /><br /><sub>新機能ガイド</sub></td>
  </tr>
</table>

<p align="center">
  <img src=".github/assets/screenshots/en/desktop-player.webp" width="880" alt="ワイド画面の再生画面" /><br />
  <sub>ワイド画面の再生画面：番組、放送ログ、聴取可能エリアの地図</sub>
</p>

<p align="center">
  <img src=".github/assets/screenshots/en/desktop-dark.webp" width="880" alt="ワイド画面のホーム（ダークモード）" /><br />
  <sub>ワイド画面のホーム（ダークモード）</sub>
</p>

スクリーンショットは英語表示の Web 版です。Windows 版・Android 版もほぼ同じ画面です。

## 概要

Radikall は、Radiko が公式に提供する47都道府県すべての日本の放送局をカバーするクロスプラットフォームのラジオクライアントです。エリア制限も IP 制限もなく、ネットワークにつながっていれば世界中どこからでも聴けます。

ライブ放送に加えて、過去7日間に放送された番組はタイムフリーで聴き直せます。好きな時点、好きな曲から再生できます。Windows と Android にはネイティブアプリがあり、iPhone・iPad・Mac では Web 版をホーム画面や Dock に追加すれば、アプリと同じように使えます。

本プロジェクトは [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko) のアイデア・リバースエンジニアリングの手法・インスピレーションによって実現しました。あのリポジトリなしには、このネイティブアプリの実装ははるかに困難だったでしょう。

## 機能

### 聴く

- 全国の放送局一覧：47都道府県の放送局がすべて並び、エリアを切り替えずにワンタップで再生
- ライブとタイムフリー：過去7日間の番組はすべて聴き直せます。再生画面でシークバーを押さえたまま左へ。指を離すとその時点から再生し、右端まで戻せばライブに戻ります。青はライブ、赤はタイムフリー
- 15秒戻し・30秒送り。タイムフリー再生中は、ロック画面や通知のコントロールでもシークできます
- 放送ログ：番組ごとに流れた曲の一覧。曲の右の ▶ でその曲から再生
- 番組表：7日前から6日後まで、radiko の放送日（深夜は 24:00、25:00 表記）で表示。スマホでは1日ずつ、ワイド画面では週表示
- 聴取可能エリアの地図：実際の輪郭の日本地図で、その局が聴ける都道府県を表示

### 番組を探す

- 番組・出演者・放送局を検索：中国語（簡体・繁体）、ローマ字、韓国語、英語で入力しても、日本語の表記に直して探します
- みんなが聴いている：エリアで過去7日間によく聴かれたタイムフリー番組
- 番組詳細：番組紹介、毎週の放送枠、次回の放送日時、過去1週間の放送。ワンタップでタイムフリー再生、お知らせ、お気に入り
- 放送局カードを長押しすると、放送中の番組の確認、再生、お気に入り登録ができます

### マイ

- 放送局と番組のお気に入り。編集モードで削除でき、取り消しもできます
- 放送開始のお知らせ：開始時、5分前、15分前。毎週のお知らせも可
- 聴取履歴と、途中まで聴いたタイムフリー番組の「続きから聴く」

### その他

- 新機能ガイド：新しいバージョンを初めて開くと新機能を紹介し、使う場面で一度だけヒントを表示。「設定 › 情報」からもう一度見られます
- 設定：起動時のエリア、起動時の自動再生、スリープタイマー、アラーム、Wi-Fi のみ再生とモバイルデータの確認、ライト / ダークテーマ、デスクトップの閉じるボタンの動作、ドライブモード
- Windows のタスクトレイから再生操作
- 新しいバージョンが出るとアプリ内でお知らせ
- 表示言語：简体中文、繁體中文、English、日本語、한국어

## 使用前に

ソースからビルドせずにアプリを使いたいだけなら、まずこのセクションを読んでください。

### Windows

1. GitHub Releases ページから最新の Windows インストーラー（`Radikall-Setup-<バージョン>.exe`）をダウンロードします。
2. 先に **VLC メディアプレーヤー**をインストールします。
3. デスクトップ版の再生は `vlcj` 経由で `libVLC` を使うため、VLC をインストールしてから Radikall を起動してください。

推奨環境：

- Windows 10 または Windows 11
- 64 ビットシステム
- 安定したインターネット接続

### Android

1. GitHub Releases ページから最新の Android APK をダウンロードします。
2. Android に求められたら、提供元不明のアプリのインストールを許可します。
3. 旧バージョンが入っている場合は、そのまま上書きインストールできます。設定は引き継がれます。

推奨環境：

- Android 7.0 以降
- 安定した Wi-Fi またはモバイルネットワーク

### iOS

1. Safari で [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev) を開きます。
2. 「共有 › ホーム画面に追加」をタップし、ホーム画面から起動します。

### macOS

1. Safari で [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev) を開きます。
2. デスクトップまたは Dock に追加すれば使えます。

### ソースからビルド

自分でビルドする場合は、まず以下をインストールしてください：

- Git
- JDK 24（フルインストール）
- Node.js LTS と npm
- Android SDK 35 を含む Android Studio
- Platform Tools / `adb`
- デスクトップ版の再生テスト用に、Windows では VLC メディアプレーヤー

次に実行します：

```powershell
.\gradlew.bat :desktopApp:run
.\gradlew.bat :androidApp:installDebug
```

Web 版をローカルで開発するには、リポジトリ直下の `.dev.vars.example` を `.dev.vars` にコピーして十分に長いランダムな文字列を入れ、ターミナルを2つ開きます：

```powershell
# ターミナル 1：Cloudflare Worker（API と音声プロキシ）
cd webApp
npm install
npm run dev:cloudflare

# ターミナル 2：フロントエンド
cd webApp
npm run dev
```

そのあと `http://localhost:5173` を開きます。

### Web App のソースデプロイ

```bash
cd webApp
npm install
npm run build:cloudflare
npx wrangler login
npx wrangler secret put RADIKALL_SESSION_SECRET
npm run deploy:cloudflare
```

## リリースビルド

### Windows

```powershell
# Step 1: Build the distributable
.\gradlew.bat :desktopApp:createReleaseDistributable

# Step 2: Package the installer
& "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" tools\installer\radikall-setup.iss
```

出力：

- `desktopApp/build/compose/binaries/main-release/Radikall-Setup-<バージョン>.exe`

### Android

1. `keystore.properties.example` を `keystore.properties` にコピーし、キーストアのパス、パスワード、エイリアスを書きます。このファイルは `.gitignore` に入っているので、リポジトリには入りません。
2. 実行します：

```powershell
.\gradlew.bat :androidApp:assembleRelease
```

出力：

- `androidApp/build/outputs/apk/release/androidApp-release.apk`（v1・v2・v3 の署名付き）

注意：

- `keystore.properties` がなくてもビルドできますが、署名なしの `*-unsigned.apk` になります。
- リリース版を Android Studio の「Generate Signed APK」ウィザードで作らないでください。v2 しか署名されず、一部の端末のインストーラーで入らなくなります。
- 旧バージョンに上書きインストールするには、旧バージョンと同じ鍵で署名する必要があります。
- コマンドラインでのリリースビルドは、ウィザードの出力先 `androidApp/release/` を消します。残したい APK があれば先に移してください。
- このプロジェクトは **1つのユニバーサル Android APK** をビルドします。ABI 分割や解像度分割は使っていません。

## 技術スタック

Radikall は Kotlin Multiplatform 構成で、ほかに Web 版があります：

- `shared/`：共通のビジネスロジック、Compose UI、テーマ、ローカライズ、設定、放送局データ、再生状態、番組表、タイムフリー、検索、マイ
- `androidApp/`：Android ホストアプリ、`Media3 ExoPlayer`、システムのメディアコントロール、お知らせとアラーム、戻る操作、APK のパッケージング
- `desktopApp/`：Compose Desktop のシェル、カスタムタイトルバー、タスクトレイ連携、Windows 向けパッケージング、ウィンドウの挙動
- `webApp/`：React + TypeScript の Web 版（PWA）と、`webApp/worker/` にある radiko の認証・セッション・HLS プロキシを担う Cloudflare Worker
- `webProxy/`：任意で使えるローカルの Ktor プロキシ。`shared/` を再利用し、Worker と同じ API を提供
- `iosApp/`：iOS ネイティブのシェル（未公開。iPhone では Web 版を使ってください）

主な技術：

- Kotlin 2.1.0
- Compose Multiplatform 1.7.3
- Material 3
- Ktor 3
- kotlinx.serialization
- kotlinx.datetime
- Coil 3
- Android `Media3 ExoPlayer` + `MediaSession`
- デスクトップは `vlcj` + ローカル HLS プロキシで再生
- React 18 + TypeScript + Vite、`hls.js`（Apple 端末ではシステム標準の HLS）、`vite-plugin-pwa`
- Cloudflare Workers（`wrangler`）
- JVM Preferences / Android の設定永続化
- アプリ内の多言語システム（簡体字中国語、繁体字中国語、英語、日本語、韓国語）

## デザイン言語

このカラーパレットは偶然ではなく、意図的に選ばれたものです。

- `#D0104C` は**韓紅花 / karakurenai**
- `#005CAF` は**瑠璃 / RURI**
- `#113285` は**紺青 / konjyo**

**韓紅花 / karakurenai** は、染料・織物・儀式・東アジアの伝統的な色名と結びついた、鮮やかな歴史的な赤の感覚を持ちます。平安時代、この極めて彩度の高い深紅を染め出すには、莫大な量の紅花（サフラワー）の花びらを要し、その費用は非常に高価なものでした。そのため、最高位の貴族の富と権力の象徴となり、かつて日本の朝廷によって庶民の使用を絶対に禁じた「禁色」に定められました。百人一首の在原業平の名歌「ちはやぶる神代もきかず龍田川からくれなゐに水くくるとは」は、まさにこの韓紅花の絢爛さと濃烈さを借りて、川面を染め尽くす紅葉の圧倒的な美しさを詠んでいます。

**瑠璃 / RURI** は仏教の「七宝」のひとつに数えられます。病を癒し寿命を延ばす仏・薬師如来が住まう東方の浄土は「東方浄瑠璃世界」と呼ばれます。そのため、この色は日本の歴史を通じて、神聖・清浄・無垢、そして神秘的な宗教的力と結びついてきました。古代の日本ではこの色の原料を産出することができず、すべてが険しいシルクロードを渡って運ばれてきました。奈良の正倉院には聖武天皇の時代の「瑠璃杯」が今も完全な姿で保存されており、当時それは単なる色ではなく、遠い西域と極楽浄土への想像を体現するものでした。

**紺青 / konjyo** は織物・絵具・夜・海・遠方の深い青をもたらします。古来の日本画において、紺青は藍銅鉱（アジュライト）を磨り潰して作られた伝統的な天然鉱物顔料です。職人は鉱石を砕いた後、水簸法（すいひほう）で分離し、最も粒子が粗く色の深い層を紺青として取り出しました。飛鳥・奈良時代の古墳壁画（高松塚古墳など）や格式高い屏風絵に広く用いられていました。江戸時代後期、ヨーロッパで発明された合成顔料「プルシアンブルー」が日本に伝わり、「紺青」あるいは「ベロ藍」と呼ばれるようになりました。この新しい紺青は安価で発色が鮮やかなうえに褪色しにくく、従来の青色顔料の制約を一気に打ち破りました。葛飾北斎はこの新しい「紺青」を大量に用いて世界を驚かせた《神奈川沖浪裏》を生み出し、浮世絵風景画（名所絵）の全面的な隆盛を直接後押ししました。

この3色はいずれも「日本と世界のつながり」を象徴しています。このアプリでこれらの色を選んだのは、シンプルなことを伝えたかったからです：ラジオは、人よりも海を越えやすい。

## プロジェクト構成

```text
radiko-app/
|-- androidApp/        Android アプリ
|-- desktopApp/        Windows デスクトップアプリ
|-- shared/            共通ロジックと Compose UI
|-- webApp/            Web 版（PWA）と Cloudflare Worker
|-- webProxy/          任意のローカル Ktor プロキシ
|-- iosApp/            iOS ネイティブのシェル（未公開）
|-- tools/             インストーラーのスクリプト、地図・検索辞書などのデータ生成スクリプト
|-- docs/              リリースノートと技術メモ
|-- .github/assets/    ロゴとスクリーンショット
`-- README.md
```

## 謝辞

特別な感謝を：

- [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko)
- [Natural Earth](https://www.naturalearthdata.com/)：聴取可能エリアの地図データ（パブリックドメイン）
- [OpenCC](https://github.com/BYVoid/OpenCC)：検索で使う中国語・日本語漢字の変換表
- Codex
- Claude Code

## フォロー

このプロジェクトが気に入ったら、私の作品やソーシャルプラットフォームをフォローしてください：

- [baudstudio.com](https://baudstudio.com)

## 免責事項

Radikall は非公式のサードパーティクライアントアプリケーションです。Radiko Co., Ltd. およびその放送パートナーとは、いかなる関係・承認・提携もありません。

Radiko® は Radiko Co., Ltd. の登録商標です。本アプリケーションを通じてアクセスされるすべてのラジオコンテンツ・局ロゴ・番組データ・音声ストリームは、Radiko Co., Ltd. および各放送権利者の所有物です。本アプリケーションはこれらのコンテンツをホスト・キャッシュ・保存・再配布しません。

本プロジェクトは個人利用および技術的な教育・研究目的のみを意図しています。本ソフトウェアの商業的利用は許可されていません。

本ソフトウェアは公開されているネットワークインターフェースを通じてデータにアクセスします。ユーザーは、自身の利用が所在地の法律・規制・利用規約に準拠しているかどうかを自ら確認する責任を負います。

本ソフトウェアを使用することにより、ご自身の責任においてご利用いただくことに同意したものとみなします。本プロジェクトの開発者は、本ソフトウェアの使用または誤用から生じるいかなる法的・技術的またはその他の結果についても責任を負いません。
