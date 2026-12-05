<h1 align="center">Radikall</h1>

<p align="center">
  <img src=".github/assets/logo3.png" alt="Radikall logo" width="260" />
</p>

<p align="center">
  Windows, Android, 웹(iPhone / Mac)을 위한 일본 라디오 클라이언트 — 전 세계 어디서나 모든 Radiko 방송국을 듣고, 지난 7일 방송을 다시 들을 수 있습니다.
</p>

<p align="center">
  <a href="https://baudstudio.com">baudstudio.com</a>
</p>

<p align="center">
  <a href="README.md">English</a> | <a href="README.zh-CN.md">简体中文</a> | <a href="README.zh-TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.ko.md">한국어</a>
</p>

## 시작하기 전에

야마시타 타츠로의 라쿠텐카드 선데이 송북(山下達郎の楽天カード サンデー・ソングブック)을 더 편하게 듣기 위해 이 앱을 만들었습니다. 곧 여름이네요 — Big Wave 앨범을 들을 시간입니다.

덧붙여 한마디 하자면, Claude는 정말 인색합니다. 사용량 제한이 순식간에 사라지더군요.

### 2026.12.05 업데이트 (1.0.2)

드디어 다시 듣기가 됩니다. 일요일 오후에 놓친 선데이 송북도 일주일 안이라면 따라잡을 수 있고, 듣고 싶은 곡으로 바로 건너뛸 수도 있어요. 검색, 즐겨찾기, 방송 시작 알림도 함께 넣었습니다. 새 버전을 처음 열면 짧은 안내가 새 기능이 어디 있는지 알려 줍니다.

### 2026.11.15 업데이트 (1.0.1)

1.0.0에서 1.0.1로 숫자만 살짝 바뀌었지만, 사실 정말 큰 업데이트입니다. UI부터 밑바닥 네트워크 버그까지 거의 전부 새로 칠했습니다. 아니, 차라리 다 부수고 리모델링했다고 하는 편이 맞겠네요. 겨울이 왔습니다. 크리스마스와 새해는 어떻게 보낼지 다들 정하셨나요?

## 스크린샷

<table>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/home.webp" width="260" alt="홈" /><br /><sub>홈: 전국 방송국과 지금 방송 중인 프로그램</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/player.webp" width="260" alt="재생 화면" /><br /><sub>재생 화면: 파란색은 생방송</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/replay.webp" width="260" alt="다시 듣기" /><br /><sub>다시 듣기: 빨간 무대, 끌 수 있는 진행 바</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/log.webp" width="260" alt="방송 기록" /><br /><sub>방송 기록: 원하는 곡부터 듣기</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/schedule.webp" width="260" alt="전체 편성표" /><br /><sub>전체 편성표</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/search.webp" width="260" alt="검색" /><br /><sub>검색: ‘sunday songbook’으로 サンデー・ソングブック 찾기</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/detail.webp" width="260" alt="프로그램 상세" /><br /><sub>프로그램 상세: 다시 듣기, 매주 알림, 즐겨찾기</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/library.webp" width="260" alt="보관함" /><br /><sub>보관함: 즐겨찾기, 알림, 기록</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/welcome.webp" width="260" alt="새 기능 안내" /><br /><sub>새 기능 안내</sub></td>
  </tr>
</table>

<p align="center">
  <img src=".github/assets/screenshots/en/desktop-player.webp" width="880" alt="넓은 화면의 재생 화면" /><br />
  <sub>넓은 화면의 재생 화면: 프로그램, 방송 기록, 청취 가능 지역 지도</sub>
</p>

<p align="center">
  <img src=".github/assets/screenshots/en/desktop-dark.webp" width="880" alt="넓은 화면의 홈(다크 모드)" /><br />
  <sub>넓은 화면의 홈(다크 모드)</sub>
</p>

스크린샷은 영어로 표시한 웹 버전입니다. Windows와 Android 앱도 거의 같은 화면입니다.

## 개요

Radikall은 Radiko가 공식 제공하는 47개 도도부현의 모든 일본 방송국을 아우르는 크로스 플랫폼 라디오 클라이언트입니다. 위치 잠금도 IP 잠금도 없어 인터넷이 연결된 세계 어디서나 들을 수 있습니다.

생방송뿐 아니라 지난 7일 동안 방송된 프로그램을 다시 들을 수 있고(radiko의 タイムフリー), 원하는 순간이나 원하는 곡부터 재생할 수 있습니다. Windows와 Android는 네이티브 앱이 있고, iPhone, iPad, Mac에서는 웹 버전을 홈 화면이나 Dock에 추가하면 앱처럼 쓸 수 있습니다.

이 프로젝트는 [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko)의 아이디어, 리버스 엔지니어링 경로, 그리고 영감 덕분에 가능했습니다. 그 저장소 없이는 이 네이티브 앱 방식에 도달하기 훨씬 어려웠을 것입니다.

## 기능

### 듣기

- 전국 방송국 목록: 47개 도도부현의 방송국이 모두 있어, 지역을 바꾸지 않고 한 번에 재생
- 생방송과 다시 듣기: 지난 7일 방송을 모두 다시 들을 수 있습니다. 재생 화면에서 진행 바를 누른 채 뒤로 끌고, 손을 떼면 그 순간부터 재생됩니다. 오른쪽 끝까지 끌면 생방송으로 돌아갑니다. 파란색은 생방송, 빨간색은 다시 듣기
- 15초 뒤로, 30초 앞으로. 다시 듣기 중에는 잠금 화면과 알림의 재생 컨트롤로도 탐색할 수 있어요
- 방송 기록: 프로그램마다 나온 곡 목록. 곡 옆의 ▶를 누르면 그 곡부터 재생
- 전체 편성표: 7일 전부터 6일 뒤까지, radiko의 방송일 기준(심야는 24:00, 25:00으로 표기). 휴대폰은 하루씩, 넓은 화면은 주간 보기
- 청취 가능 지역 지도: 실제 윤곽의 일본 지도로 방송국을 들을 수 있는 도도부현을 표시

### 프로그램 찾기

- 프로그램, 진행자, 방송국 검색: 중국어(간체·번체), 로마자, 한국어, 영어로 입력해도 일본어 표기로 바꿔서 찾아요
- 많이 듣는 다시 듣기: 지역에서 지난 7일 동안 많이 다시 들은 프로그램
- 프로그램 상세: 소개, 매주 방송 시간대, 다음 방송 시간, 지난 일주일의 방송. 한 번에 다시 듣기, 알림, 즐겨찾기
- 방송국 카드를 길게 누르면 지금 방송 중인 프로그램 보기, 재생, 즐겨찾기

### 보관함

- 방송국과 프로그램 즐겨찾기. 편집 모드에서 지울 수 있고, 실행 취소도 됩니다
- 방송 시작 알림: 시작할 때, 5분 전, 15분 전. 매주 반복도 가능
- 청취 기록과, 듣다 만 다시 듣기 프로그램의 ‘이어 듣기’

### 기타

- 새 기능 안내: 새 버전을 처음 열면 새 기능을 소개하고, 필요한 순간에 한 번 더 알려 줍니다. ‘설정 › 정보’에서 다시 볼 수 있어요
- 설정: 시작 지역, 실행 시 자동 재생, 수면 타이머, 알람, Wi-Fi에서만 재생과 모바일 데이터 확인, 라이트 / 다크 테마, 데스크톱 닫기 버튼 동작, 운전 모드
- Windows 트레이 재생 제어
- 새 버전이 나오면 앱에서 알림
- 표시 언어: 简体中文, 繁體中文, English, 日本語, 한국어

## 사용 전에

소스에서 빌드하지 않고 앱만 사용하려면 이 섹션을 먼저 읽어 주세요.

### Windows

1. GitHub Releases 페이지에서 최신 Windows 설치 파일(`Radikall-Setup-<버전>.exe`)을 내려받습니다.
2. 먼저 **VLC 미디어 플레이어**를 설치합니다.
3. 데스크톱 재생은 `vlcj`를 통해 `libVLC`를 사용하므로, VLC를 설치한 뒤 Radikall을 실행하세요.

권장 환경:

- Windows 10 또는 Windows 11
- 64비트 시스템
- 안정적인 인터넷 연결

### Android

1. GitHub Releases 페이지에서 최신 Android APK를 내려받습니다.
2. Android에서 요청하면 출처를 알 수 없는 앱의 설치를 허용합니다.
3. 이전 버전이 설치되어 있다면 그 위에 바로 설치하면 됩니다. 설정은 유지됩니다.

권장 환경:

- Android 7.0 이상
- 안정적인 Wi-Fi 또는 모바일 네트워크

### iOS

1. Safari에서 [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev)를 엽니다.
2. ‘공유 › 홈 화면에 추가’를 누른 뒤 홈 화면에서 실행합니다.

### macOS

1. Safari에서 [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev)를 엽니다.
2. 데스크톱이나 Dock에 추가하면 바로 쓸 수 있습니다.

### 소스에서 빌드

직접 빌드하려면 먼저 다음을 설치하세요:

- Git
- JDK 24 전체 설치
- Node.js LTS와 npm
- Android SDK 35가 포함된 Android Studio
- Platform Tools / `adb`
- 데스크톱 재생 테스트용 Windows의 VLC 미디어 플레이어

그다음 실행합니다:

```powershell
.\gradlew.bat :desktopApp:run
.\gradlew.bat :androidApp:installDebug
```

웹 버전을 로컬에서 개발하려면, 저장소 루트의 `.dev.vars.example`을 `.dev.vars`로 복사해 충분히 긴 무작위 문자열을 넣고 터미널 두 개를 엽니다:

```powershell
# 터미널 1: Cloudflare Worker (API와 오디오 프록시)
cd webApp
npm install
npm run dev:cloudflare

# 터미널 2: 프런트엔드
cd webApp
npm run dev
```

그다음 `http://localhost:5173`을 엽니다.

### Web App 소스 배포

```bash
cd webApp
npm install
npm run build:cloudflare
npx wrangler login
npx wrangler secret put RADIKALL_SESSION_SECRET
npm run deploy:cloudflare
```

## 릴리스 빌드

### Windows

```powershell
# Step 1: Build the distributable
.\gradlew.bat :desktopApp:createReleaseDistributable

# Step 2: Package the installer
& "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" tools\installer\radikall-setup.iss
```

출력:

- `desktopApp/build/compose/binaries/main-release/Radikall-Setup-<버전>.exe`

### Android

1. `keystore.properties.example`을 `keystore.properties`로 복사하고 키스토어 경로, 비밀번호, 별칭을 적습니다. 이 파일은 `.gitignore`에 있어 저장소에 올라가지 않습니다.
2. 실행합니다:

```powershell
.\gradlew.bat :androidApp:assembleRelease
```

출력:

- `androidApp/build/outputs/apk/release/androidApp-release.apk` (v1, v2, v3 서명 포함)

참고:

- `keystore.properties`가 없어도 빌드되지만, 서명되지 않은 `*-unsigned.apk`가 나옵니다.
- 릴리스 버전을 Android Studio의 ‘Generate Signed APK’ 마법사로 만들지 마세요. v2만 서명되어 일부 휴대폰의 설치 프로그램에서 설치되지 않습니다.
- 이전 버전 위에 설치하려면 이전 버전과 같은 키로 서명해야 합니다.
- 명령줄 릴리스 빌드는 마법사의 출력 폴더 `androidApp/release/`를 지웁니다. 남겨 둘 APK가 있으면 먼저 옮겨 두세요.
- 이 프로젝트는 **하나의 범용 Android APK**를 빌드하며, ABI 분할이나 해상도 분할은 사용하지 않습니다.

## 기술 경로

Radikall은 Kotlin Multiplatform 구조이고, 따로 웹 버전이 있습니다:

- `shared/`: 공유 비즈니스 로직, Compose UI, 테마, 현지화, 설정, 방송국 데이터, 재생 상태, 편성표, 다시 듣기, 검색, 보관함
- `androidApp/`: Android 호스트 앱, `Media3 ExoPlayer`, 시스템 미디어 컨트롤, 알림과 알람, 뒤로 가기, APK 패키징
- `desktopApp/`: Compose Desktop 셸, 사용자 지정 제목 표시줄, 트레이 연동, Windows 패키징, 데스크톱 창 동작
- `webApp/`: React + TypeScript 웹 버전(PWA)과, `webApp/worker/`에 있는 radiko 인증·세션·HLS 프록시를 맡는 Cloudflare Worker
- `webProxy/`: 선택해서 쓰는 로컬 Ktor 프록시. `shared/`를 재사용하며 Worker와 같은 API를 제공
- `iosApp/`: iOS 네이티브 셸(미출시, iPhone에서는 웹 버전을 사용하세요)

주요 기술:

- Kotlin 2.1.0
- Compose Multiplatform 1.7.3
- Material 3
- Ktor 3
- kotlinx.serialization
- kotlinx.datetime
- Coil 3
- Android `Media3 ExoPlayer` + `MediaSession`
- 데스크톱 `vlcj` + 로컬 HLS 프록시로 재생
- React 18 + TypeScript + Vite, `hls.js`(Apple 기기는 시스템 기본 HLS), `vite-plugin-pwa`
- Cloudflare Workers(`wrangler`)
- JVM Preferences / Android 설정 저장
- 앱 내 다국어 시스템(간체 중국어, 번체 중국어, 영어, 일본어, 한국어)

## 디자인 언어

이 팔레트는 우연이 아니라 의도적으로 선택되었습니다.

- `#D0104C`는 **韓紅花 / karakurenai**
- `#005CAF`는 **瑠璃 / RURI**
- `#113285`는 **紺青 / konjyo**

**韓紅花 / karakurenai**는 염료, 직물, 의식, 동아시아 전통 색 이름과 결합된 선명한 역사적 붉은색의 감각을 담고 있습니다. 헤이안 시대에 이 극도로 채도 높은 짙은 붉은색을 염색하려면 엄청난 양의 잇꽃(紅花, 사플라워) 꽃잎이 필요했고, 그 비용은 매우 막대했습니다. 그리하여 최고위 귀족의 부와 권력의 상징이 되었으며, 한때 일본 조정에 의해 서민의 사용이 절대적으로 금지된 '금색(禁色)'으로 지정되었습니다. 백인일수(百人一首)에 수록된 아리와라노 나리히라의 명구 "치하야부루 / 카미요모 키카즈 / 타츠타가와 / 카라쿠레나이니 / 미즈 쿠쿠루토와"는 바로 이 카라쿠레나이의 화려함과 짙음을 빌려, 타츠타 강 수면을 가득 덮은 단풍잎의 압도적인 광경을 읊은 것입니다.

**瑠璃 / RURI**는 불교의 '칠보(七寶)' 중 하나로 꼽힙니다. 질병을 치유하고 수명을 연장하는 부처인 약사여래가 거하는 동방 정토는 '동방 정유리 세계(東方淨瑠璃世界)'라 불립니다. 그러므로 이 색은 일본 역사 내내 신성함, 청정함, 순결함, 그리고 신비로운 종교적 힘과 결부되어 왔습니다. 고대 일본에서는 이 색의 원료를 생산할 수 없었고, 모두 험난한 실크로드를 거쳐 운반되어야 했습니다. 나라의 쇼소인(正倉院)에는 쇼무 천황 시대의 '유리배(瑠璃杯)'가 지금도 온전히 보존되어 있으며, 당시 그것은 단순한 색이 아니라 먼 서역과 극락 정토에 대한 상상을 체현하는 것이었습니다.

**紺青 / konjyo**는 직물, 안료, 밤, 바다, 거리의 깊은 파란색을 가져옵니다. 초기 일본화에서 곤조는 남동석(藍銅鑛, 아주라이트)을 갈아 만든 전통 천연 광물 안료였습니다. 장인들은 광석을 분쇄한 후 수비법(水飛法)으로 분리하여, 입자가 가장 굵고 색이 가장 짙은 층을 곤조로 취했습니다. 아스카·나라 시대의 고분 벽화(다카마쓰즈카 고분 등)와 고급 병풍화에 널리 사용되었습니다. 에도 시대 후기에는 유럽에서 발명된 합성 안료 '프러시안 블루(Prussian Blue)'가 일본에 전해져 '곤조' 또는 '베로아이(ベロ藍)'라고도 불렸습니다. 이 새로운 곤조는 가격이 저렴하고 발색이 선명하며 퇴색이 적어, 전통 청색 안료의 한계를 단번에 돌파했습니다. 가쓰시카 호쿠사이는 바로 이 새로운 '곤조'를 대량으로 사용하여 세계를 놀라게 한 《가나가와 해변의 높은 파도 아래(神奈川沖浪裏)》를 탄생시켰으며, 이는 우키요에 풍경화(명소에)의 전면적인 번영을 직접적으로 이끌었습니다.

이 세 가지 색은 모두 '일본과 세계의 교류'를 상징합니다. 저는 이 앱에서 이 색들을 사용하여 단순한 한 가지를 전달하고 싶었습니다: 라디오는 사람보다 쉽게 바다를 건넙니다.

## 프로젝트 구조

```text
radiko-app/
|-- androidApp/        Android 앱
|-- desktopApp/        Windows 데스크톱 앱
|-- shared/            공유 로직과 Compose UI
|-- webApp/            웹 버전(PWA)과 Cloudflare Worker
|-- webProxy/          선택용 로컬 Ktor 프록시
|-- iosApp/            iOS 네이티브 셸(미출시)
|-- tools/             설치 파일 스크립트, 지도·검색 사전 등 데이터 생성 스크립트
|-- docs/              릴리스 노트와 기술 문서
|-- .github/assets/    로고와 스크린샷
`-- README.md
```

## 감사의 말

특별한 감사를:

- [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko)
- [Natural Earth](https://www.naturalearthdata.com/): 청취 가능 지역 지도 데이터(퍼블릭 도메인)
- [OpenCC](https://github.com/BYVoid/OpenCC): 검색에 쓰는 중국어·일본어 한자 변환표
- Codex
- Claude Code

## 팔로우

이 프로젝트가 마음에 든다면 제 작업과 소셜 플랫폼을 팔로우해 주세요:

- [baudstudio.com](https://baudstudio.com)

## 면책 조항

Radikall은 비공식 서드파티 클라이언트 애플리케이션입니다. Radiko Co., Ltd. 또는 그 방송 파트너와는 어떠한 제휴, 보증, 연계 관계도 없습니다.

Radiko®는 Radiko Co., Ltd.의 등록 상표입니다. 이 애플리케이션을 통해 접근하는 모든 라디오 콘텐츠, 방송국 로고, 프로그램 데이터 및 오디오 스트림은 Radiko Co., Ltd. 및 각 방송권 보유자의 소유입니다. 이 애플리케이션은 해당 콘텐츠를 호스팅, 캐시, 저장 또는 재배포하지 않습니다.

이 프로젝트는 개인 사용 및 교육·기술 연구 목적으로만 제작되었습니다. 이 소프트웨어의 상업적 사용은 허용되지 않습니다.

이 소프트웨어는 공개적으로 관찰 가능한 네트워크 인터페이스를 통해 데이터에 접근합니다. 사용자는 자신의 사용이 해당 지역의 법률, 규정 및 서비스 약관을 준수하는지 스스로 확인할 책임이 있습니다.

이 소프트웨어를 사용함으로써 귀하는 본 면책 조항을 읽고 이해했으며 자신의 책임 하에 소프트웨어를 사용하는 것에 동의하는 것으로 간주됩니다. 본 프로젝트의 개발자는 이 소프트웨어의 사용 또는 오용으로 인해 발생하는 어떠한 법적, 기술적 또는 기타 결과에 대해서도 책임을 지지 않습니다.
