# 런모니 / Runmoni

현재 공개 APK는 **0.35.0-dev (빌드 70)** 서명 개발 프리뷰입니다. Android 10 이상을 지원합니다.

[APK 다운로드](https://github.com/wjdals988/runmoni/releases/download/v0.35.0-dev/runmoni-0.35.0-dev.apk) · [대시보드](https://coldbrewventi.vercel.app/projects/runmoni) · [개선 37건과 검증 범위](docs/ROADMAP_035.md)

야외 러닝 준비에서 코스를 열고 거리, 운동 시간, 귀가 시각 또는 저장 경로의 지점으로 반환 알림을 설정하세요. 실제 회차는 안전한 곳에서 직접 표시하세요. GPS와 페이스를 바탕으로 한 예상이며 실외 경로와 기기별 알림 동작은 현장 확인이 필요합니다.

### 0.7.0-dev 당시의 기록

당시 공개 APK는 **0.7.0-dev/code29 개발 프리뷰**입니다. [다운로드](https://github.com/wjdals988/runmoni/releases/tag/v0.7.0-dev) · [대시보드](https://coldbrewventi.vercel.app/projects/runmoni) · [게시 근거](docs/RELEASE_REVIEW_0.7.0_20261116.md). 실제 APK출처는 `ca54251a780f56b60aaecce0dbeb94a4f33061ed`이며 후속 문서·피드 커밋과 구분합니다. 기존 보관키를 사용합니다. 휴대폰·Google 로그인·운영 저장 성공은 별도 확인 대상입니다.

차분한 색·여백·아이콘으로 앱과 위젯을 정리하고, 동일UID 서버 확인 연결 유지·출발 전 약100m 공유 선택·벡터 지도·원본 포즈의 산타/곰/골든 의복을 반영했습니다. [실제 화면과 검토](docs/app-review/2026-11-15-companion/README.md). 미승인 수영복은 포함하지 않습니다.

지도는 별도 지도 키 없이 MapLibre Native/OpenFreeMap을 사용하며, 지도 조회 영역은 지도 제공자에게 드러날 수 있습니다. 출처와 실패 시 재시도를 표시하고 무료공용 서비스의 가용성을 보장하지 않습니다. 정확한 GPS 원본/지갑은 기기 데이터이고 약100m 위치 공개는 별도 계정별 동의·실제 러닝 중 전송입니다.

---

## 이전 공개·개발 시점 기록

아래 버전·지도/환경 설명은 당시 이력입니다. 현재 상태는 위 공개 링크와 새 검토 문서를 따릅니다.

# 런모니 / Runmoni — 현재 공개0.3.9-dev

현재 공개 APK는 **실기기 검증 전 개발 프리뷰0.3.9-dev(code21)**다. [구현 PR](https://github.com/wjdals988/runmoni/pull/39) · [APK](https://github.com/wjdals988/runmoni/releases/download/v0.3.9-dev/runmoni-0.3.9-dev.apk) · [릴리스](https://github.com/wjdals988/runmoni/releases/tag/v0.3.9-dev) · [운영 대시보드](https://coldbrewventi.vercel.app/projects/runmoni) · [게시 검증](docs/RELEASE_REVIEW_0.3.9_20261110.md).

현재 세션을 확인하는 러닝 위젯, OSM 실제 배경·구간 분리 지도, GPX/계정 요약 백업/삭제에 접근하는 독립 기록 페이지와 홈·프로필 위계를 반영했다. 새 러닝/GPS 자동 시작이나 기존 기록·보유권·포인트 초기화는 추가하지 않았다. 실제 타일 지도 조회 영역은 제공자에게 드러나며 Google 요약 백업과 기기 원본 GPS/포인트 보관은 별개다. 0.3.9-dev/code21, 219,456,174bytes, SHA256 `57895b0237d09ba91b6c73a47da42e67bd8485ccd31f0406cb0ea0a8c1d965a3`, 실제 APK 출처 C `fc08fe08bd0cb87770be56350684f55a41a37c85`. 서명 CI42771920281 JVM141·실패/오류/skip0, release lint오류0/경고73. source6 로컬 TEST debug는 JVM141·실패/오류/skip0, lint오류0/경고43이다. Android는 source4 핵심16 보존과 source6 새3개(러닝1·5탭1·실제320dp/font2 상세1)를 구분한다. 단일 source6에서19개를 새 실행한 것이 아니다. 휴대폰·Google 로그인·운영 쓰기·야외 GPS·Doze/OEM·API31이상·공개 서명 APK 직접 실행·사용자 시각 승인은 별도 미검증이다.

live7는 제한된 실제 Android debug 관측이고 공개 APK 직접 실행은 아니다. 실제 Main/런처/SystemUI는 Firebase를 비활성화하고 세션 전용 제공 CA·프록시를 쓴 local debug7/API29/AOSP/TCG·합성 GPS 근거다. 제품 배포 TLS 설정은 바꾸지 않았다. 새 네이티브 HTTPS 타일6개는 live2의 독립 관측이며 live7는 그 캐시를 재사용할 수 있다. 공개 서명 APK·일반 휴대폰의 TLS 실행을 대신하지 않는다.


---

아래는 이전 공개/개발 시점의 보존 이력이며 현재 상태는 위 게시 검증을 따른다.

# 런모니 / Runmoni

현재 공개 APK는 **실기기 검증 전 개발 프리뷰0.3.8-dev(code20)**입니다. [APK](https://github.com/wjdals988/runmoni/releases/download/v0.3.8-dev/runmoni-0.3.8-dev.apk) · [릴리스](https://github.com/wjdals988/runmoni/releases/tag/v0.3.8-dev) · [대시보드](https://coldbrewventi.vercel.app/projects/runmoni) · [게시 검증](docs/RELEASE_REVIEW_0.3.8_20261107.md).

0.3.8-dev/code20, 219,246,942bytes, SHA256 `c4b484900795defb6d2d5b47d7f9b3545ed99174a07445c2e52edf51937ac76c`, 실제 APK 출처 C `f55bdd6343770847e2284a75faf40063c22a5951`. 우상단 버전/레드닷/설정의 겹침을 수정했습니다. 기존 러닝·계정·꾸미기를 유지하며 이번 검증은 기본9+native2의 업데이트 UI 범위입니다. 휴대폰·Google 로그인·운영 쓰기·야외 GPS·Doze/OEM·API31+·공개 서명 APK 실행·사용자 시각 승인은 미검증이다.

## 지금 구현한 범위

| 영역 | 구현 | 확인해야 할 경계 |
|---|---|---|
| 러닝 | 위치 foreground service, 기기 내 Room 저장, 일시정지/재개, 중단 복구, 거리/시간/페이스/1km 구간, GPX 내보내기·삭제 | 야외 GPS 정확도·화면 끔·배터리·제조사 절전은 실기기 검증 필요 |
| 크루·파티 | Firebase 익명 닉네임, 크루 목록/가입과 소속 파티 생성/참가/보존삭제, 정원·역할/공지·실시간 채팅 | 최신 규칙 소유자 게시 완료 보고. 목록 수동/작업 후 갱신, 열린 채팅만 구독. 운영 쓰기·두 휴대폰/Google 복구는 미검증. 크루장 이양/신고는 후속 |
| 탐색 | NAVER Maps 연결 지점과 실제 경로 표시, 미니미 표시 | 지도 키 없으면 GPS 경로 캔버스 사용. 지도 배경 인증은 미검증 |
| 위치 공유 | 기존 HTTP 성인 파일럿의 명시 동의·15초 게시/45초 만료 코드 보존 | 기본 Firebase 방에서는 정확 위치를 전송하지 않음. 대중 공개 지도는 후속 |
| 음성·DJ 음악 | 기존 LiveKit·별도 음악 트랙/음량·외부 앱 캡처·Opus bridge 코드 보존 | Firebase 방은 음성/음악 방송 미지원. 실제 서버·2대 기기 송출은 미검증 |
| 나·꾸미기 | 일/월/년 기록, 남녀·0P, 루트 전체 화면 옷장·단순 목록, 기본13+비기본23=36개 실제 표시, 독립 색상·기기 저장,9분류/13슬롯/58개 ID·보유권·포인트 보존 | 미준비22개는 기존 선택을 보존하되 새 선택 제한. 새 품목은 자기 부위 색0/같은 품목 사용자색 유지. 새 의복 시각 승인·수영복·58종 완성은 별도. 기기/서버 지갑은 별개 |
| Google 계정·요약 백업 | 설정 포함 APK, 별도 Google 세션, 선택한 기록1건의 요약 백업/조회·삭제, 연결·휴대폰 점검 | CI의 설정 일치와 실제 계정 선택/백업은 별개. 익명 방 계정과 자동 병합하지 않음. GPS 원본·마일리지 제외 |

네트워크나 음악 실패로 GPS 기록을 멈추지 않는 구조입니다. OS 강제 종료 뒤에는 자동 연속 기록을 주장하지 않고, 저장된 지점부터 사용자 복구를 제공합니다. 빈 화면에 가짜 러너·가짜 GPS 기록을 넣지 않습니다.

## 앱 정보와 업데이트

나 탭 하단의 버전 행 또는 설정의 ‘앱 정보 · 버전 · 지원’에서 설치 버전·업데이트 내역·대시보드·GitHub·148개 라이브러리/SDK 고지·문제 신고를 볼 수 있습니다. 새 공개 APK가 확인되면 레드닷과 안내를 표시하고, 사용자가 확인한 뒤 다운로드 링크를 엽니다. APK 자동 다운로드/설치는 하지 않습니다. 앱을 켜거나 다시 화면에 띄울 때 32KiB 이하의 공개 버전 정보를 확인합니다. 같은 화면에서 30초 이내에 반복되는 요청은 생략하며 연결 실패 시 마지막으로 검증한 업데이트 안내를 유지합니다.

마일리지는 미니미 꾸미기 전용 포인트입니다. 기본 1km=100P이며 기기/파일럿 서버 지갑은 별개입니다. 서버 지급에는 GPS 검증·일일 한도가 적용됩니다. 프로필 포인트 옆 안내 아이콘에서 사용 안내를 확인할 수 있습니다.

[디자인 기준](DESIGN.md) · [화면 감사](docs/DESIGN_AUDIT.md) · [앱 정보·코스 설계](docs/APP_INFORMATION_AND_COURSES.md). 코스 탐색·공개·파티 브리핑은 이번에는 설계 확정이며 실제 구현/배포는 후속입니다.

0.1.4 서명 APK의 실제 화면8장·아이콘1개와 이전1.3 화면16장은 [화면 확인 기록](docs/SCREENSHOT_REVIEW_20261025.md)에 정리했습니다. 배치·상태38/38과 JVM30/30을 통과했지만 본인 Google/Firebase 로그인·원격 백업 성공은 아직0회입니다. 새 Google 버튼은 기기 계정 추가 화면까지 열었으나 사용자가 Google시스템 오류를 보고했습니다. 이후 사용자 지시로 AVD를 제외하며 PC 브라우저 지연의 원인을 해결됐다고 표현하지 않습니다. [네트워크 진단 경계](docs/UPDATE_NETWORK_DIAGNOSIS.md).

0.1.5의 [미니미 GIF·검사 근거](docs/design/avatars/v0.4.0/README.md)는 거절된 v0.4 렌더러를 호스트 Java2D로 실행한 이력입니다. 실제 Android 캡처로 표시하지 않습니다. 당시 APK의 PNG63개·manifest·서명 확인 결과는 [이전 검증 기록](docs/VALIDATION.md)에 보존하며, 이번0.1.6 공개 프리뷰의 원화 승인이나 실행 결과로 합산하지 않습니다.

## 빌드

JDK 17 이상(현재 JDK 21), Android SDK 36, Gradle 8.13이 필요합니다. `local.properties`에 `sdk.dir`을 넣습니다. 지도는 선택 사항이며 `NAVER_MAP_CLIENT_ID`를 같은 파일 또는 환경변수로 넣습니다. 비밀 서버 키는 APK에 넣지 않습니다.

```powershell
# 기본: 다운로드 없이, 작업자 1개
.\scripts\build.ps1
# 최초 의존성 설치 또는 캐시 부족 때만
.\scripts\build.ps1 -Online -IncludeDeviceTests
```

스크립트는 이미 설치된 Gradle을 찾으며 오프라인 실행 중 배포판을 자동 다운로드하지 않습니다. 처음부터 만드는 PC에서는 Gradle 설치와 최초 온라인 빌드가 필요합니다. 앱 APK 기본 위치는 `app/build/outputs/apk/debug/app-debug.apk`입니다.

## 선택 가능한 로컬 HTTP 파일럿

기본 Firebase 방은 [공유 방 안내](docs/FIREBASE_COMMUNITY.md)를 따릅니다. 아래는 기존 HTTP API를 개발/검증할 때만 사용하는 별도 경로입니다. Firebase 인증 토큰을 HTTP 파일럿에 보내지 않습니다.

보안 제약(2026-10-24): `cloudflared` 및 이를 대체하는 외부 공개 터널을 사용하지 않습니다. 로컬·USB 연결을 기본으로 하며, 테스트를 위한 서버 외부 공개나 방화벽 예외를 추가하지 않습니다. 작업 지침은 `AGENTS.md`에 기록합니다.

```powershell
python -m venv backend/.venv
backend/.venv/Scripts/python.exe -m pip install -r backend/requirements.lock.txt
# 채팅에 비밀 키를 붙여 넣지 말고, backend/.env에 로컬 설정
Copy-Item backend/.env.example backend/.env
# RUNMONI_PILOT_INVITE를 원하는 테스트 코드로 설정 후
.\backend\run.ps1
```

고급 설정에서 HTTP 서버 주소를 명시적으로 선택한 경우의 파일럿 세션은 Firebase와 별개입니다. 기존 초대코드 방식은 제한된 파일럿 경로이며 공개 방의 기본 진입은 닉네임으로 목록/생성/입장입니다. 초대코드는 본인 인증이나 성인 인증을 제공하지 않습니다. 계정 복구는 후속 작업입니다.

- USB: `adb reverse tcp:8787 tcp:8787`, 앱 주소 `http://127.0.0.1:8787`
- 에뮬레이터: 위 reverse 또는 앱 주소 `http://10.0.2.2:8787`
- HTTP는 위 루프백/에뮬레이터 주소에만 허용. 외부 서비스는 HTTPS 필요

인터넷 없이 개인 러닝 기록·기기 미니미를 사용할 수 있습니다. Firebase 연결은 공개 방과 별도 Google 요약 백업에 사용합니다. 개인 GPS 원본·지갑/보유 내역은 기기에 유지하며 Firebase 방에서는 HTTP 자동 동기화/정확 위치 게시를 차단합니다. 지도 SDK의 실제 인증과 LiveKit 서버/두 기기 통화는 미검증입니다. 기존 Supabase 파일은 과거 검토 이력입니다.

## 마일리지

거리 10m당 1P, 즉 1km당 100P입니다. 현재 테스트 기간에는 모든 아이템을0P로 획득·선택 저장하며 기존 포인트/보유 내역은 유지합니다. 서버는 GPS를 다시 계산하고 기본 하루 10000P 상한을 적용합니다. 위치 정확도 30m 초과, 60초 초과 공백, 8m/s 초과 이동, 다른 segment 연결은 거리에서 제외합니다. 서버 검사는 부정 이용을 완전히 막는 인증 수단이 아닙니다.

기기 지갑은 로컬 러닝 ID별 1회 지급하며 서버 계정 지갑으로 자동 이관하지 않습니다. 서버 동기화 기록은 재시도에도 1회 지급합니다. 기록 삭제는 이미 지급된 마일리지를 취소하지 않습니다.

## 검증·계획

- [개발 이어가기](docs/DEVELOPMENT_CONTINUATION.md): 최신 공개 상태·확인 출처·바로 착수할 작업
- [기능·UI/UX 우선순위](docs/DEVELOPMENT_PRIORITIES.md): 작업별 완료 조건과 후속 순서
- [Firebase 공유 방·휴대폰 확인](docs/FIREBASE_COMMUNITY.md): 현재 기본 연결과 실기기 순서
- [검증 기록](docs/VALIDATION.md): 실행한 테스트와 미검증 항목
- [Firebase 실제 계정·백업 검증 순서](docs/FIREBASE_DEVICE_CHECK.md): 본인 Google 로그인 이후 수동 백업·조회·삭제·계정 전환
- [구현 계획](docs/IMPLEMENTATION.md): 탭 책임·후속 순서·출시 조건
- [변경 이력](CHANGELOG.md)
- [로컬 API 계약](backend/API.md)
- [음성·음악 구성](docs/AUDIO.md)
- [Supabase 이관 준비](supabase/README.md)
- [Firebase 무료 프로젝트 준비 가이드](docs/FIREBASE_SETUP.md): Android 설정·Google 제공자·소유자 전용 Rules 준비.
- [Firebase 첫 단계 구현과 검증 경계](docs/FIREBASE_IMPLEMENTATION.md), [Rules와 실제 Emulator 검증](firebase/README.md)
- [서명 APK 확인 기록](docs/RELEASE.md), [0.1.1-dev 릴리스 설명](docs/RELEASE_NOTES_0.1.1-dev.md)

현재 개발 APK는 소규모 기능 검증용입니다. 대중 서비스 완료 버전으로 취급하지 않습니다.

## DB와 인터넷 운영 상태

개인 GPS·기록은 기기의 Room을 사용합니다. 기본 공용 방의 닉네임 프로필·방·멤버·메시지는 Firebase Authentication/Firestore를 사용하고, Google 기록 요약은 별도 계정의 본인 전용 경로에 저장합니다. 원본 GPS·포인트·보유권을 공용 방으로 이전하지 않습니다. HTTP 파일럿의 SQLite는 선택 가능한 기존 개발 경로로 보존합니다.

0.2.1 APK에는 실제 프로젝트의 Android 설정을 포함했습니다. 소유자가2026-11-02(한국 시간) 제공자·지문·Secret·규칙·색인 설정1~5번 완료를 보고했고, CI에서 실제 보관 인증서·현재 Android OAuth·운영 공개 목록 읽기를 확인했습니다. 실제 익명 방 쓰기·두 휴대폰 채팅·Google 로그인/요약 백업은 [휴대폰 확인](docs/FIREBASE_COMMUNITY.md#휴대폰에서-확인하는-순서)이 남아 있습니다.

Firebase 방은 음성/음악 방송·실시간 정확 위치 공유를 지원하지 않습니다. 익명 방 계정과 Google 요약 계정을 자동 병합하지 않으며 Google에 연결한 크루 프로필의 재연결 경로를 구현했으나 실제 다른 기기 복원은 미검증입니다. 연결하지 않은 익명 프로필은 재설치 후 복구를 보장하지 않습니다. LiveKit·audio bridge 운영이나 별도 유료 서버는 이번 연결에 생성하지 않았습니다.

## 릴리스 서명

공식 배포는 GitHub Actions의 동일한 새 보관 키를 사용합니다. 현재 공개 인증서 정책은 [config/android-release-signing.json](config/android-release-signing.json)이며 환경마다 키를 만들지 않습니다. 아래 PowerShell 경로는 로컬 보관 키용입니다. 기존 Windows의 이전 키가 자동으로 새 배포 키와 같아지는 것은 아니므로 배포 절차는 [클라우드 릴리스](docs/CLOUD_ANDROID_RELEASE.md)를 따릅니다.

`scripts/build-release.ps1`은 `.secrets/signing.properties`가 있을 때만 서명 APK를 빌드합니다. 서명 키·비밀번호는 `.secrets/`에 보관하고 Git에서 제외합니다. 소유자는 이 폴더를 별도로 안전하게 백업해야 하며, 향후 업데이트는 같은 키를 사용해야 합니다. 첫0.1.0-dev 디버그 APK와 공개 서명 APK의 인증서는 다르므로 테스트 설치를 교체할 때는 기존 테스트 앱을 지우고 설치해야 합니다.
