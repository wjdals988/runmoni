# 캐주얼 SD 러너

[이전 표시 결과](../casual-sd-share/casual-sd.png)에서 눈과 볼만 바꿔서는 사용자가 선택한 캐릭터의 윤곽과 표정을 살리기 어려웠다. 새 캐릭터에는 시안의 둥근 턱과 부드럽게 휘는 앞머리, 큰 눈동자, 볼의 짧은 사선을 적용했다.

## 원화와 동작

- 사용자가 고른 3번 시안과 후속 남녀 시안을 기준으로 이미지 생성 도구에서 [기본 얼굴](../../../app/src/main/assets/avatars/sd-runner/heads.png), [남성 헤어](../../../app/src/main/assets/avatars/sd-runner/indigo.png), [여성 헤어](../../../app/src/main/assets/avatars/sd-runner/chestnut.png)를 제작했다. [Pikatang 워크숍](https://github.com/JadeYui07/pikatang-pixel-art-skill)과 [Aseprite](https://github.com/aseprite/aseprite)의 레이어 구성을 참고했다. Aseprite에서 직접 제작한 파일은 없다.
- [RunnerArtwork](../../../app/src/main/java/com/runmoni/app/avatar/RunnerArtwork.kt)에서 각 얼굴의 가까운 눈과 귀를 기준으로 안경과 귀 장비를 배치한다. 복장, 팔다리, 신발과 장비는 Android Canvas에서 프레임별로 그린다. 캐릭터가 달릴 때 뒷다리와 뒷팔, 앞다리, 몸통과 착용품, 앞팔, 얼굴 순서로 합성한다.
- 256×384 프레임과 90ms 간격의 8개 자세를 유지한다. 양쪽 다리와 팔은 네 프레임 차이로 움직인다. 정지 화면은 첫 자세를 사용한다. 앱의 미니미, 피팅과 썸네일, 지도, 사진과 영상은 공통 표시 함수를 거친다.
- 과거 버전의 원본을 검증하는 테스트에는 기존 그리기 함수를 유지했다. 사용자에게 보이는 화면은 기존 비트맵을 변형하는 단계를 거치지 않는다. 아이템 번호와 구매 기록을 이전하거나 초기화하지 않는다.

## 검수 결과

- 오프라인 디버그 빌드에서 JVM 테스트 324개와 Android 10 에뮬레이터의 관련 테스트 7개가 통과했다.
- [새 착장 비교](new-wardrobe.png)와 [달리기 8단계](casual-sd.png)를 확인했다. 기본값 포함 남성 108개, 여성 106개의 선택지를 부위별로 하나씩 바꿔 첫 자세의 전체 픽셀 해시를 비교했다. 중복된 여성용 코랄 신발의 테두리와 헤어 원화 경계를 수정하고 재검사했다. 모든 착장 조합을 검사한 것은 아니다.
- [옷장](closet-hair-411-fixture.png)에서 헤어 썸네일을 확인했고 [사진 편집](share-photo-tabs.png)에서는 저장 PNG와 미리보기를 대조했다.
- [완주 카드](video-card-5s-end.png)는 테스트 기록으로 5초 H.264 MP4를 생성했다. 갤러리 저장본과 원본의 바이트가 일치했고 FFmpeg로 720×1280 영상 75프레임을 모두 디코딩했다. [드론뷰 테스트 좌표](video-course-10s-end.png)와 촬영 영상 합성은 프레임 단위로 확인했다. 실기기와 실제 지도 다운로드는 검증하지 않았다.
