# 흑백 테마와 공유 편집 검수

| 기존 아이콘 | 변경한 아이콘 | 원형 리소스 | 앱 내 48px |
| --- | --- | --- | --- |
| ![기존 청록색 아이콘](https://raw.githubusercontent.com/wjdals988/runmoni/3929be9d37d0641ce2b67c6954ded196f08cc849/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png) | ![흑연색 아이콘](../../../app/src/main/res/mipmap-xxxhdpi/ic_launcher.png) | ![원형](../../../app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png) | ![Android 내부 로고](brand-full-tile-48.png) |

흰색 R의 기울기와 안쪽 공간을 유지했다. 홈과 위젯은 검정과 흰색을 중심으로 구성하고 상태를 알리는 색과 캐릭터의 색은 살렸다. Android 런처는 기기 설정에 따라 아이콘 외곽을 결정한다. 위의 원형은 별도 PNG 리소스다.

| 러닝 중 홈 | 코스 드론뷰 | 촬영 영상 |
| --- | --- | --- |
| ![홈](home-active-run-390.png) | ![경로 투명도](video-course-options-390.png) | ![기록 투명도 35%](video-footage-options-390.png) |

사진 편집에서 ‘포함 정보 → 경로 윤곽’을 선택하면 ‘기록’ 도구에 코스 투명도가 나타난다. 수치와 코스는 따로 조절한다. 드론뷰는 경로와 출발점을, 촬영 영상은 기록 글자와 배경을 함께 조절한다. 100%에서도 드론뷰의 지도와 미니미 이동으로 위치가 드러날 수 있다.

[사진 코스 원본](share-card-route-square-fixture.png) · [코스 투명도 50%](share-card-route-faded.png) · [야간 위젯](widget-night-idle-font2-native-fixture.png)

## 검사 범위

Android 10 에뮬레이터에서 14개 검사가 통과했다. 아이콘 4개, 영상·사진 편집 UI 3개, 영상 렌더링 3개, 공유 PNG 1개, 위젯 2개, 홈 1개다. 최초 검사에서 슬라이더 높이가 44dp로 측정돼 Material 손잡이를 48dp로 바꾼 후 다시 검사했다. APK의 어댑티브 아이콘과 앱 내 로고를 확인하고, 별도로 다섯 밀도의 기본·원형 PNG를 같은 벡터 윤곽으로 내보냈다.

화면은 검수용 데이터다. 사진의 PNG 재저장, 영상의 코스 선과 촬영 기록 패널 합성, 기록 투명도 35% 조작, 이전 공유 초안 복원을 확인했다. 이번 검사에서는 실물 단말과 완성 MP4 재생을 검증하지 않았다. JVM 검사 324개와 색상 대비 검사 59개도 통과했다.

## 0.21.0-dev 공개 빌드

Android 10 에뮬레이터에서 0.20.0-dev의 게스트 홈까지 진입한 다음, 기존 키로 서명한 0.21.0-dev를 덮어 설치했다. 첫 실행에서 기존 게스트 선택이 유지돼 새 R 아이콘과 흑백 홈이 열렸다. [업데이트 직후 화면](home-signed-021.png) · [서명 빌드](https://github.com/wjdals988/runmoni/actions/runs/49285815187) · [APK와 검증 파일](https://github.com/wjdals988/runmoni/releases/tag/v0.21.0-dev)
